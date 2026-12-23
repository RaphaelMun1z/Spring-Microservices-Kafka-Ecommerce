package io.github.ecommerce.order_service;

import io.github.ecommerce.order_service.services.OrderService;
import io.github.ecommerce.order_service.services.ProductClient;
import io.github.ecommerce.order_service.services.CustomerClient;
import io.github.ecommerce.order_service.entities.AddressSnapshot;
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
    @MockitoBean ProductClient products;
    @MockitoBean CustomerClient customers;
    @Autowired JdbcTemplate jdbc;
    @Autowired SagaOutbox outbox;
    @Autowired io.micrometer.tracing.Tracer tracer;
    @Autowired io.micrometer.tracing.propagation.Propagator propagator;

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
