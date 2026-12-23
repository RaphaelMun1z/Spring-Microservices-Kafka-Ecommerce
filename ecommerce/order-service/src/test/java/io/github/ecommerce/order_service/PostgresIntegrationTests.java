package io.github.ecommerce.order_service;

import io.github.ecommerce.order_service.services.OrderService;
import io.github.ecommerce.order_service.services.ProductClient;
import io.github.ecommerce.order_service.services.CustomerClient;
import io.github.ecommerce.order_service.entities.AddressSnapshot;
import io.github.ecommerce.order_service.entities.SkuSnapshot;
import io.github.ecommerce.order_service.entities.DiscountRule;
import io.github.ecommerce.order_service.services.PricingService;
import io.github.ecommerce.order_service.services.RevenueService;
import io.github.ecommerce.order_service.entities.RevenueEntry;
import io.github.ecommerce.order_service.entities.RevenueEntry.Source;
import io.github.ecommerce.order_service.entities.RevenueEntry.Activity;
import java.time.LocalDate;
import java.time.ZoneId;
import io.github.ecommerce.order_service.exceptions.models.BusinessException;
import java.time.Instant;
import java.util.concurrent.*;
import java.util.Map;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import static org.mockito.Mockito.*;
import io.github.ecommerce.order_service.messaging.SagaOutbox;
import io.github.ecommerce.order_service.messaging.events.SagaMessage;
import io.github.ecommerce.order_service.messaging.events.SagaMessage.Type;
import io.github.ecommerce.order_service.dtos.req.*;
import io.github.ecommerce.order_service.enums.*;
import io.github.ecommerce.order_service.exceptions.models.DuplicatedResourceException;
import java.math.BigDecimal;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationToken;
import static org.junit.jupiter.api.Assertions.*;

@EnabledIfEnvironmentVariable(named = "RUN_POSTGRES_TESTS", matches = "true")
@SpringBootTest(properties = {
    "spring.datasource.url=${TEST_DATABASE_URL}",
    "spring.datasource.username=${TEST_DATABASE_USERNAME}",
    "spring.datasource.password=${TEST_DATABASE_PASSWORD}",
    "spring.kafka.listener.auto-startup=false"
})
class PostgresIntegrationTests {
    @Autowired OrderService service;
    @Autowired PricingService pricing;
    @Autowired RevenueService revenue;
    @MockitoBean ProductClient products;
    @MockitoBean CustomerClient customers;
    @Autowired JdbcTemplate jdbc;
    @Autowired SagaOutbox outbox;
    @Autowired io.micrometer.tracing.Tracer tracer;
    @Autowired io.micrometer.tracing.propagation.Propagator propagator;

    @Test
    void keepsVariantPhysicalAndFiscalSnapshotWhenCatalogChanges() {
        String product = UUID.randomUUID().toString();
        String key = UUID.randomUUID().toString();
        var sku = new SkuSnapshot("family", "Fixture", 250, 300, 200, 30, "61091000", null,
            Map.of("cor", "azul", "tamanho", "M"));
        when(products.quote(List.of(product))).thenReturn(Map.of(product,
            new ProductClient.Quote(product, "SKU M", new BigDecimal("25.50"), "BRL", sku)));
        var request = new CreateOrderReqDTO(List.of(new OrderItemReqDTO(product, 1)), PaymentMethodEnum.PIX, "sku-fixture");
        var created = service.createOrder(request, key);
        quote(product, "Changed", new BigDecimal("30.00"));
        var replay = service.createOrder(request, key);
        assertEquals(created.id(), replay.id());
        assertEquals(sku, replay.items().getFirst().sku());
        assertEquals("61091000", jdbc.queryForObject("select sku_snapshot ->> 'ncm' from order_items where id = ?",
            String.class, created.items().getFirst().id()));
        assertEquals(new BigDecimal("25.50"), replay.items().getFirst().unitPrice());
    }

    @Test
    void persistsActiveTraceContextWithOutbox() {
        String product = UUID.randomUUID().toString();
        quote(product, "Fixture", BigDecimal.TEN);
        var span = tracer.nextSpan().name("fixture-checkout").start();
        try (var scope = tracer.withSpan(span)) {
            var headers = new java.util.HashMap<String, String>();
            propagator.inject(span.context(), headers, java.util.Map::put);
            assertTrue(headers.containsKey("traceparent"), "Propagator: " + propagator.getClass().getName() +
                ", fields: " + propagator.fields() + ", injected: " + headers.keySet());
            var order = service.createOrder(new CreateOrderReqDTO(List.of(new OrderItemReqDTO(product, 1)),
                PaymentMethodEnum.PIX, "trace-fixture"), UUID.randomUUID().toString());
            String context = jdbc.queryForObject("select traceparent from saga_outbox where order_id = ?",
                String.class, order.id());
            assertNotNull(context);
            assertTrue(context.contains(span.context().traceId()));
        } finally {
            span.end();
        }
    }

    @Test
    void bindsCustomerAndScopesIdempotencyToVerifiedSubject() {
        String product = UUID.randomUUID().toString();
        String key = UUID.randomUUID().toString();
        String firstCustomer = UUID.randomUUID().toString();
        String secondCustomer = UUID.randomUUID().toString();
        quote(product, "Fixture", BigDecimal.TEN);
        UUID addressId = UUID.randomUUID();
        when(customers.address(eq(addressId), eq("SHIPPING"), anyString())).thenReturn(snapshot(addressId, "1"));
        var request = new CreateOrderReqDTO(List.of(new OrderItemReqDTO(product, 1)), PaymentMethodEnum.PIX, null, addressId, null);
        try {
            authenticate(firstCustomer);
            var first = service.createOrder(request, key);
            assertEquals(firstCustomer, first.customerId());
            assertEquals(addressId, first.shippingAddress().addressId());
            when(customers.address(eq(addressId), eq("SHIPPING"), anyString())).thenReturn(snapshot(addressId, "2"));
            assertEquals("1", service.createOrder(request, key).shippingAddress().number());
            assertEquals(first.id(), service.createOrder(request, key).id());
            assertThrows(DuplicatedResourceException.class, () -> service.createOrder(
                new CreateOrderReqDTO(request.items(), request.paymentMethod(), null, UUID.randomUUID(), null), key));
            authenticate(secondCustomer);
            var second = service.createOrder(request, key);
            assertNotEquals(first.id(), second.id());
            assertEquals(secondCustomer, second.customerId());
            assertThrows(io.github.ecommerce.order_service.exceptions.models.NotFoundException.class,
                () -> service.findOrder(first.id()));
        } finally {
            SecurityContextHolder.clearContext();
        }
    }

    private void quote(String product, String name, BigDecimal price) {
        when(products.quote(List.of(product))).thenReturn(Map.of(product,
            new ProductClient.Quote(product, name, price, "BRL")));
    }

    private AddressSnapshot snapshot(UUID id, String number) {
        return new AddressSnapshot(id, "Fixture", "Street", number, null, null, "City", "Region", "12345", "BR");
    }

    private void authenticate(String subject) {
        var jwt = Jwt.withTokenValue("fixture").header("alg", "RS256").subject(subject).claim("client_id", "ecommerce-bff").build();
        SecurityContextHolder.getContext().setAuthentication(new JwtAuthenticationToken(jwt, List.of()));
    }

    @Test
    void catalogDeactivationMaintainsExistingOrderSnapshot() {
        String product = UUID.randomUUID().toString();
        quote(product, "Produto de teste", BigDecimal.TEN);
        var request = new CreateOrderReqDTO(List.of(new OrderItemReqDTO(product, 2)), PaymentMethodEnum.PIX, null);
        var order = service.createOrder(request, null);
        when(products.quote(List.of(product))).thenThrow(new io.github.ecommerce.order_service.exceptions.models.NotFoundException("Inativo"));
        assertThrows(io.github.ecommerce.order_service.exceptions.models.NotFoundException.class,
            () -> service.createOrder(request, null));
        assertEquals(new BigDecimal("20.00"), service.findOrder(order.id()).totalAmount());
        assertEquals("Produto de teste", service.findOrder(order.id()).items().getFirst().productName());
    }

    @Test
    void failedAddressValidationDoesNotPersistOrderOrOutbox() {
        String customer = UUID.randomUUID().toString();
        String product = UUID.randomUUID().toString();
        UUID addressId = UUID.randomUUID();
        var request = new CreateOrderReqDTO(List.of(new OrderItemReqDTO(product, 1)),
            PaymentMethodEnum.PIX, null, addressId, null);
        when(customers.address(eq(addressId), eq("SHIPPING"), anyString()))
            .thenThrow(new io.github.ecommerce.order_service.exceptions.models.NotFoundException("Endereço inválido"));
        try {
            authenticate(customer);
            assertThrows(io.github.ecommerce.order_service.exceptions.models.NotFoundException.class,
                () -> service.createOrder(request, UUID.randomUUID().toString()));
            assertEquals(0, service.listOrders(0, 20).getTotalElements());
            verifyNoInteractions(products);
        } finally {
            SecurityContextHolder.clearContext();
        }
    }

    @Test
    void keepsPriceSnapshotAndReturnsSameOrderForIdempotencyKey() {
        String product = UUID.randomUUID().toString();
        String key = UUID.randomUUID().toString();
        quote(product, "Fixture", new BigDecimal("10.00"));
        var request = new CreateOrderReqDTO(List.of(new OrderItemReqDTO(product, 2)),
            PaymentMethodEnum.PIX, "customer");
        var first = service.createOrder(request, key);
        quote(product, "Renamed fixture", new BigDecimal("15.00"));
        var replay = service.createOrder(request, key);
        assertEquals(first.id(), replay.id());
        assertNull(first.creationPublishedAt());
        assertEquals(new BigDecimal("20.00"), service.findOrder(first.id()).totalAmount());
        assertThrows(DuplicatedResourceException.class, () -> service.createOrder(
            new CreateOrderReqDTO(List.of(new OrderItemReqDTO(product, 1)), PaymentMethodEnum.PIX, "customer"), key));
        assertEquals(1, countEvents(first.id(), Type.RESERVE));
        var payload = jdbc.queryForObject(
            "select payload from saga_outbox where order_id = ? and message_type = 'RESERVE'", String.class, first.id());
        var command = outbox.decode(first.id(), payload);
        assertEquals(new BigDecimal("20.00"), command.amount());
        assertEquals(List.of(new SagaMessage.Item(product, 2)), command.items());
    }

    @Test
    void processesSagaWithIdempotentCancellationAndIgnoresLatePayment() {
        String product = UUID.randomUUID().toString();
        quote(product, "Fixture", new BigDecimal("10.00"));
        var order = service.createOrder(new CreateOrderReqDTO(List.of(new OrderItemReqDTO(product, 1)),
            PaymentMethodEnum.PIX, "customer"), UUID.randomUUID().toString());
        var reserved = event(order.id(), Type.INVENTORY_RESERVED);
        service.consume(reserved);
        service.consume(reserved);
        assertEquals(1, countEvents(order.id(), Type.REGISTER_PAYMENT));
        service.consume(event(order.id(), Type.PAYMENT_PENDING));
        assertEquals(OrderStatusEnum.AWAITING_PAYMENT, service.findOrder(order.id()).status());

        service.requestCancellation(order.id());
        service.requestCancellation(order.id());
        service.consume(event(order.id(), Type.PAYMENT_PENDING));
        assertEquals(1, countEvents(order.id(), Type.CANCEL_PAYMENT));
        var cancelled = event(order.id(), Type.PAYMENT_CANCELLED);
        service.consume(cancelled);
        service.consume(cancelled);
        assertEquals(1, countEvents(order.id(), Type.RELEASE));
        service.consume(event(order.id(), Type.INVENTORY_RELEASED));
        assertEquals(OrderStatusEnum.CANCELLED, service.findOrder(order.id()).status());
        service.consume(reserved);
        assertEquals(OrderStatusEnum.CANCELLED, service.findOrder(order.id()).status());
    }

    @Test
    void approvedPaymentRequiresInventoryConfirmationAndRefundIsIdempotent() {
        String product = UUID.randomUUID().toString();
        quote(product, "Fixture", new BigDecimal("10.00"));
        var order = service.createOrder(new CreateOrderReqDTO(List.of(new OrderItemReqDTO(product, 1)),
            PaymentMethodEnum.PIX, "customer"), UUID.randomUUID().toString());
        service.consume(event(order.id(), Type.INVENTORY_RESERVED));
        service.consume(event(order.id(), Type.PAYMENT_PENDING));
        var approval = event(order.id(), Type.PAYMENT_APPROVED);
        service.consume(approval);
        service.consume(approval);
        assertEquals(OrderStatusEnum.PAYMENT_APPROVED, service.findOrder(order.id()).status());
        assertEquals(1, countEvents(order.id(), Type.CONFIRM));
        service.consume(event(order.id(), Type.INVENTORY_CONFIRMED));
        assertEquals(OrderStatusEnum.COMPLETED, service.findOrder(order.id()).status());
        service.consume(event(order.id(), Type.PAYMENT_REFUNDED));
        assertEquals(OrderStatusEnum.REFUNDED, service.findOrder(order.id()).status());
        assertEquals(0, countEvents(order.id(), Type.RELEASE));
    }

    @Test
    void calculatesBestStackablePromotionAndCouponAndPreservesOrderAfterRuleChanges() {
        String product = UUID.randomUUID().toString();
        String code = "PROMO-" + UUID.randomUUID().toString().substring(0, 12);
        quote(product, "Fixture", new BigDecimal("10.01"));
        var promo = pricing.create(rule(product, null, DiscountRule.Kind.PERCENT, "15.00", true, null, null));
        pricing.create(rule(product, null, DiscountRule.Kind.FIXED, "1.00", true, null, null));
        var coupon = pricing.create(rule(product, code, DiscountRule.Kind.FIXED, "2.00", true, 2, 1));
        var request = new CreateOrderReqDTO(List.of(new OrderItemReqDTO(product, 1), new OrderItemReqDTO(product, 2)),
            PaymentMethodEnum.PIX, "promo-fixture", null, null, code.toLowerCase(java.util.Locale.ROOT), null);
        var quoted = service.quote(request).pricing();
        assertEquals(new BigDecimal("30.03"), quoted.subtotal());
        assertEquals(new BigDecimal("6.50"), quoted.discountAmount());
        assertEquals(new BigDecimal("23.53"), quoted.totalAmount());
        assertEquals(promo.id(), quoted.discounts().getFirst().ruleId());
        assertEquals(coupon.id(), quoted.discounts().getLast().ruleId());
        assertNull(quoted.shippingAmount());
        quoted.discounts().forEach(discount -> assertEquals(discount.amount(), discount.lines().stream()
            .map(line -> line.amount()).reduce(new BigDecimal("0.00"), BigDecimal::add)));
        assertEquals(0, activeUses(coupon.id()));
        var stale = new CreateOrderReqDTO(request.items(), request.paymentMethod(), request.customerId(), null, null,
            code, new BigDecimal("25.00"));
        assertThrows(DuplicatedResourceException.class, () -> service.createOrder(stale, "stale-" + product));
        assertEquals(0, activeUses(coupon.id()));
        var confirmed = new CreateOrderReqDTO(request.items(), request.paymentMethod(), request.customerId(), null, null,
            code, quoted.totalAmount());
        String key = UUID.randomUUID().toString();
        var order = service.createOrder(confirmed, key);
        assertEquals(quoted, order.pricing());
        assertEquals(1, activeUses(coupon.id()));
        assertEquals(1, activeUses(promo.id()));
        assertThrows(BusinessException.class, () -> service.createOrder(confirmed, UUID.randomUUID().toString()));
        service.consume(event(order.id(), Type.INVENTORY_RESERVED));
        var payment = jdbc.queryForObject("select payload from saga_outbox where order_id = ? and message_type = 'REGISTER_PAYMENT'",
            String.class, order.id());
        assertEquals(new BigDecimal("23.53"), outbox.decode(order.id(), payment).amount());
        pricing.deactivate(coupon.id());
        pricing.update(promo.id(), rule(product, null, DiscountRule.Kind.FIXED, "5.00", true, null, null));
        quote(product, "Modified", new BigDecimal("25.00"));
        assertEquals(quoted, service.createOrder(confirmed, key).pricing());
        assertEquals(quoted, service.findOrder(order.id()).pricing());
        var withoutCoupon = new CreateOrderReqDTO(request.items(), request.paymentMethod(), request.customerId());
        assertThrows(DuplicatedResourceException.class, () -> service.createOrder(withoutCoupon, key));
        service.requestCancellation(order.id());
        assertEquals(1, activeUses(coupon.id()));
        service.consume(event(order.id(), Type.PAYMENT_CANCELLED));
        var released = event(order.id(), Type.INVENTORY_RELEASED);
        service.consume(released);
        service.consume(released);
        assertEquals(0, activeUses(coupon.id()));
        assertEquals(0, activeUses(promo.id()));
        assertEquals(OrderStatusEnum.CANCELLED, service.findOrder(order.id()).status());
    }

    @Test
    void serializesConcurrentCouponUseAndReleasesOnlyAfterCompensation() throws Exception {
        String product = UUID.randomUUID().toString();
        String code = "ONCE-" + UUID.randomUUID().toString().substring(0, 12);
        quote(product, "Fixture", new BigDecimal("20.00"));
        var coupon = pricing.create(rule(product, code, DiscountRule.Kind.FIXED, "3.00", false, 1, null));
        var automatic = pricing.create(rule(product, null, DiscountRule.Kind.FIXED, "5.00", true, null, null));
        var start = new CountDownLatch(1);
        try (var executor = Executors.newFixedThreadPool(2)) {
            Callable<String> checkout = () -> {
                start.await();
                try {
                    return service.createOrder(new CreateOrderReqDTO(List.of(new OrderItemReqDTO(product, 1)),
                        PaymentMethodEnum.PIX, UUID.randomUUID().toString(), null, null, code, null),
                        UUID.randomUUID().toString()).id();
                } catch (BusinessException unavailable) {
                    return null;
                }
            };
            var first = executor.submit(checkout);
            var second = executor.submit(checkout);
            start.countDown();
            var ids = java.util.stream.Stream.of(first.get(15, TimeUnit.SECONDS), second.get(15, TimeUnit.SECONDS))
                .filter(java.util.Objects::nonNull).toList();
            assertEquals(1, ids.size());
            assertEquals(1, activeUses(coupon.id()));
            assertEquals(0, activeUses(automatic.id()));
            String id = ids.getFirst();
            assertEquals(new BigDecimal("17.00"), service.findOrder(id).totalAmount());
            service.consume(event(id, Type.INVENTORY_REJECTED));
            assertEquals(1, activeUses(coupon.id()));
            service.consume(event(id, Type.PAYMENT_CANCELLED));
            service.consume(event(id, Type.INVENTORY_RELEASED));
            assertEquals(OrderStatusEnum.FAILED, service.findOrder(id).status());
            assertEquals(0, activeUses(coupon.id()));
            var replacement = service.createOrder(new CreateOrderReqDTO(List.of(new OrderItemReqDTO(product, 1)),
                PaymentMethodEnum.PIX, "replacement", null, null, code, null), UUID.randomUUID().toString());
            assertEquals(new BigDecimal("17.00"), replacement.totalAmount());
        }
    }

    @Test
    void validatesValidityQuantityAndShippingCouponWithoutInventingFreight() {
        String product = UUID.randomUUID().toString();
        String code = "FREIGHT-" + UUID.randomUUID().toString().substring(0, 12);
        quote(product, "Fixture", new BigDecimal("20.00"));
        Instant now = Instant.now();
        var expired = new DiscountRule.Definition("Expired", null, DiscountRule.Kind.FIXED, new BigDecimal("10.00"),
            product, 1, null, now.minusSeconds(120), now.minusSeconds(60), false, null, null);
        pricing.create(expired);
        pricing.create(new DiscountRule.Definition("Quantity", null, DiscountRule.Kind.PERCENT, new BigDecimal("10.00"),
            product, 3, new BigDecimal("40.00"), now.minusSeconds(60), now.plusSeconds(3600), false, null, null));
        pricing.create(new DiscountRule.Definition("Freight", code, DiscountRule.Kind.FREE_SHIPPING, null,
            product, 1, null, now.minusSeconds(60), now.plusSeconds(3600), false, null, null));
        var regular = new CreateOrderReqDTO(List.of(new OrderItemReqDTO(product, 2)), PaymentMethodEnum.PIX, "fixture");
        assertEquals(new BigDecimal("40.00"), service.quote(regular).pricing().totalAmount());
        var bulk = new CreateOrderReqDTO(List.of(new OrderItemReqDTO(product, 3)), PaymentMethodEnum.PIX, "fixture");
        assertEquals(new BigDecimal("54.00"), service.quote(bulk).pricing().totalAmount());
        assertThrows(BusinessException.class, () -> service.quote(new CreateOrderReqDTO(regular.items(),
            regular.paymentMethod(), regular.customerId(), null, null, code, null)));
    }

    private DiscountRule.Definition rule(String product, String code, DiscountRule.Kind kind, String value,
                                         boolean stackable, Integer limit, Integer perCustomer) {
        return new DiscountRule.Definition("Fixture", code, kind, new BigDecimal(value), product, 1, null,
            Instant.now().minusSeconds(60), Instant.now().plusSeconds(3600), stackable, limit, perCustomer);
    }

    private int activeUses(String ruleId) {
        return jdbc.queryForObject("select count(*) from discount_uses where rule_id = ? and released_at is null",
            Integer.class, ruleId);
    }

    @Test
    void reportsRecognizedExternalRevenueWithAuditedCorrectionAndMeiLimit() {
        LocalDate july = LocalDate.of(2025, 7, 15);
        UUID firstId = UUID.randomUUID();
        var sale = new RevenueEntry.Request("receipt-" + firstId, Source.EXTERNAL, null, Activity.TRADE,
            july, new BigDecimal("40000.00"), true, null);
        var first = revenue.register(firstId, sale);
        assertEquals(first, revenue.register(firstId, sale));
        assertEquals("local", first.actor());
        assertThrows(DuplicatedResourceException.class, () -> revenue.register(firstId,
            new RevenueEntry.Request(sale.sourceReference(), sale.source(), null, sale.activity(), july,
                new BigDecimal("41000.00"), true, null)));
        UUID serviceId = UUID.randomUUID();
        revenue.register(serviceId, new RevenueEntry.Request("external-" + serviceId, Source.EXTERNAL, null,
            Activity.SERVICE, july.plusDays(1), new BigDecimal("1000.00"), false, null));
        UUID correctionId = UUID.randomUUID();
        revenue.register(correctionId, new RevenueEntry.Request("correction-" + correctionId, Source.EXTERNAL, null,
            Activity.TRADE, july.plusMonths(1), new BigDecimal("500.00"), true, firstId));
        assertThrows(BusinessException.class, () -> revenue.register(UUID.randomUUID(), new RevenueEntry.Request(
            "over-reversal-" + firstId, Source.EXTERNAL, null, Activity.TRADE, july.plusMonths(1),
            new BigDecimal("40000.00"), true, firstId)));
        LocalDate opened = LocalDate.of(2025, 7, 1);
        var report = revenue.report(2025, opened);
        assertEquals(new BigDecimal("40500.00"), report.referenceLimit());
        assertEquals(new BigDecimal("41000.00"), report.recognizedRevenue());
        assertEquals(new BigDecimal("500.00"), report.reversals());
        assertEquals(new BigDecimal("40500.00"), report.recordedNetRevenue());
        assertEquals(new BigDecimal("100.00"), report.percentageOfReference());
        assertFalse(report.referenceExceeded());
        assertFalse(report.expansionConditional());
        assertEquals(new BigDecimal("41000.00"), report.months().get(6).recognizedRevenue());
        assertEquals(new BigDecimal("500.00"), report.months().get(7).reversals());
        assertEquals(2, report.months().get(6).buckets().size());
        assertEquals(3, revenue.entries(2025, 0, 20).getTotalElements());
        assertEquals(new BigDecimal("110000.00"), revenue.report(2027, opened).referenceLimit());
        assertTrue(revenue.report(2027, opened).expansionConditional());
        assertEquals(new BigDecimal("140000.00"), revenue.report(2028, opened).referenceLimit());
        assertThrows(BusinessException.class, () -> revenue.report(2025, LocalDate.of(2025, 8, 1)));
    }

    @Test
    void revenueRequiresRecognizedOrderAndDoesNotAutomaticallyCountPendingOrConfirmedPayment() {
        String product = UUID.randomUUID().toString();
        quote(product, "Fixture", new BigDecimal("25.00"));
        var order = service.createOrder(new CreateOrderReqDTO(List.of(new OrderItemReqDTO(product, 1)),
            PaymentMethodEnum.PIX, "revenue-fixture"), UUID.randomUUID().toString());
        LocalDate today = LocalDate.now(ZoneId.of("America/Sao_Paulo"));
        UUID recordId = UUID.randomUUID();
        var entry = new RevenueEntry.Request("order-sale-" + recordId, Source.ECOMMERCE, order.id(), Activity.TRADE,
            today, new BigDecimal("25.00"), true, null);
        service.consume(event(order.id(), Type.INVENTORY_RESERVED));
        service.consume(event(order.id(), Type.PAYMENT_PENDING));
        assertThrows(BusinessException.class, () -> revenue.register(recordId, entry));
        service.consume(event(order.id(), Type.PAYMENT_APPROVED));
        assertThrows(BusinessException.class, () -> revenue.register(recordId, entry));
        service.consume(event(order.id(), Type.INVENTORY_CONFIRMED));
        assertEquals(0, jdbc.queryForObject("select count(*) from fiscal_revenue_entries where order_id = ?",
            Integer.class, order.id()));
        assertEquals(entry, revenue.register(recordId, entry).data());
        assertThrows(BusinessException.class, () -> revenue.register(UUID.randomUUID(), new RevenueEntry.Request(
            "double-count-" + recordId, Source.ECOMMERCE, order.id(), Activity.TRADE, today,
            new BigDecimal("1.00"), true, null)));
    }

    private SagaMessage event(String orderId, Type type) {
        Type command = switch (type) {
            case INVENTORY_RESERVED, INVENTORY_REJECTED -> Type.RESERVE;
            case PAYMENT_PENDING, PAYMENT_REJECTED, PAYMENT_APPROVED, PAYMENT_REFUNDED -> Type.REGISTER_PAYMENT;
            case INVENTORY_CONFIRMED, INVENTORY_CONFIRMATION_FAILED -> Type.CONFIRM;
            case PAYMENT_CANCELLED -> Type.CANCEL_PAYMENT;
            case INVENTORY_RELEASED -> Type.RELEASE;
            default -> throw new IllegalArgumentException();
        };
        String payload = jdbc.queryForObject("""
            select payload from saga_outbox where order_id = ? and message_type = ?
            order by id desc limit 1
            """, String.class, orderId, command.name());
        return outbox.decode(orderId, payload).reply(type);
    }

    private int countEvents(String orderId, Type type) {
        return jdbc.queryForObject("select count(*) from saga_outbox where order_id = ? and message_type = ?",
            Integer.class, orderId, type.name());
    }
}
