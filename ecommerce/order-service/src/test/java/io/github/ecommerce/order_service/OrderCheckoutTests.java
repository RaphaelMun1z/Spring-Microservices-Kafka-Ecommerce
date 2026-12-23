package io.github.ecommerce.order_service;

import io.github.ecommerce.order_service.dtos.req.CreateOrderReqDTO;
import io.github.ecommerce.order_service.dtos.req.OrderItemReqDTO;
import io.github.ecommerce.order_service.entities.AddressSnapshot;
import io.github.ecommerce.order_service.entities.Order;
import io.github.ecommerce.order_service.enums.PaymentMethodEnum;
import io.github.ecommerce.order_service.exceptions.models.BusinessException;
import io.github.ecommerce.order_service.exceptions.models.DuplicatedResourceException;
import io.github.ecommerce.order_service.exceptions.models.NotFoundException;
import io.github.ecommerce.order_service.messaging.events.SagaMessage;
import io.github.ecommerce.order_service.messaging.SagaOutbox;
import io.github.ecommerce.order_service.repositories.OrderRepository;
import io.github.ecommerce.order_service.services.CustomerClient;
import io.github.ecommerce.order_service.services.OrderService;
import io.github.ecommerce.order_service.services.ProductClient;
import java.math.BigDecimal;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicReference;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationToken;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

class OrderCheckoutTests {
    private final OrderRepository orders = mock(OrderRepository.class);
    private final ProductClient products = mock(ProductClient.class);
    private final CustomerClient customers = mock(CustomerClient.class);
    private final SagaOutbox outbox = mock(SagaOutbox.class);
    private final OrderService service = new OrderService(outbox, orders, products, customers,
        mock(JdbcTemplate.class), new io.github.ecommerce.order_service.services.PricingService(mock(JdbcTemplate.class)), "ecommerce-bff, mobile-shop, ecommerce-bff");

    @AfterEach
    void clearIdentity() {
        SecurityContextHolder.clearContext();
    }

    @Test
    void snapshotsQuotedPriceAndAddressAndReplaysWithoutRemoteCalls() {
        authenticate("ecommerce-bff");
        UUID addressId = UUID.randomUUID();
        AddressSnapshot address = new AddressSnapshot(addressId, "Fixture", "Street", "1", null,
            null, "City", "Region", "12345", "BR");
        var request = request(addressId, addressId);
        when(customers.address(addressId, "BOTH", "fixture-token")).thenReturn(address);
        when(products.quote(List.of("p"))).thenReturn(Map.of("p",
            new ProductClient.Quote("p", "Produto original", new BigDecimal("12.34"), "BRL")));
        var stored = new AtomicReference<Order>();
        when(orders.saveAndFlush(any(Order.class))).thenAnswer(invocation -> {
            Order order = invocation.getArgument(0);
            stored.set(order);
            return order;
        });
        when(orders.findById(anyString())).thenAnswer(invocation -> Optional.of(stored.get()));
        when(orders.findByIdentityBoundAndCustomerIdAndIdempotencyKey(true, "customer", "key"))
            .thenAnswer(invocation -> Optional.ofNullable(stored.get()));

        var created = service.createOrder(request, "key");
        assertEquals(new BigDecimal("24.68"), created.totalAmount());
        assertEquals("Produto original", created.items().getFirst().productName());
        assertEquals(address, created.shippingAddress());
        assertEquals(address, created.billingAddress());
        assertEquals("customer", created.customerId());
        authenticate("mobile-shop");
        var replay = service.createOrder(request, "key");
        assertEquals(created.id(), replay.id());
        assertEquals(created.shippingAddress(), replay.shippingAddress());
        assertThrows(DuplicatedResourceException.class,
            () -> service.createOrder(request(addressId, UUID.randomUUID()), "key"));

        verify(customers).address(addressId, "BOTH", "fixture-token");
        verify(products).quote(List.of("p"));
        verify(orders).saveAndFlush(any(Order.class));
        verify(outbox).enqueue(eq(SagaMessage.INVENTORY_TOPIC), argThat(message ->
            message.type() == SagaMessage.Type.RESERVE && message.amount().equals(new BigDecimal("24.68"))));
    }

    @Test
    void rejectsMissingForeignAndMachineClientAddressesBeforePersistence() {
        authenticate("ecommerce-bff");
        assertThrows(BusinessException.class, () -> service.createOrder(request(null, null), "key"));
        UUID foreign = UUID.randomUUID();
        when(customers.address(foreign, "SHIPPING", "fixture-token"))
            .thenThrow(new NotFoundException("Endereço não encontrado."));
        assertThrows(NotFoundException.class, () -> service.createOrder(request(foreign, null), "key"));
        authenticate("machine-client");
        assertThrows(AccessDeniedException.class, () -> service.createOrder(request(foreign, null), "key"));
        authenticate("mobile-shop", "mobile-shop");
        assertThrows(AccessDeniedException.class, () -> service.createOrder(request(foreign, null), "key"));
        authenticate("mobile-shop");
        assertThrows(NotFoundException.class, () -> service.createOrder(request(foreign, null), "key"));
        verify(orders, never()).saveAndFlush(any());
        verifyNoInteractions(products, outbox);
    }

    private CreateOrderReqDTO request(UUID shipping, UUID billing) {
        return new CreateOrderReqDTO(List.of(new OrderItemReqDTO("p", 2)), PaymentMethodEnum.PIX,
            null, shipping, billing);
    }

    private void authenticate(String clientId) {
        authenticate(clientId, "customer");
    }

    private void authenticate(String clientId, String subject) {
        var jwt = Jwt.withTokenValue("fixture-token").header("alg", "RS256").subject(subject)
            .claim("client_id", clientId).build();
        SecurityContextHolder.getContext().setAuthentication(new JwtAuthenticationToken(jwt));
    }
}
