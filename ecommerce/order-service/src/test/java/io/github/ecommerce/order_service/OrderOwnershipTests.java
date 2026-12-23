package io.github.ecommerce.order_service;

import io.github.ecommerce.order_service.entities.Order;
import io.github.ecommerce.order_service.entities.OrderItem;
import io.github.ecommerce.order_service.enums.PaymentMethodEnum;
import io.github.ecommerce.order_service.exceptions.models.NotFoundException;
import io.github.ecommerce.order_service.messaging.SagaOutbox;
import io.github.ecommerce.order_service.services.ProductClient;
import io.github.ecommerce.order_service.services.CustomerClient;
import io.github.ecommerce.order_service.repositories.OrderRepository;
import io.github.ecommerce.order_service.services.OrderService;
import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationToken;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import java.math.BigDecimal;
import java.util.List;
import java.util.Optional;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

class OrderOwnershipTests {
    @Test
    void customerCannotReadOrCancelOtherCustomersOrdersOrClaimLegacyData() {
        var repository = mock(OrderRepository.class);
        var service = new OrderService(mock(SagaOutbox.class), repository,
            mock(ProductClient.class), mock(CustomerClient.class), mock(JdbcTemplate.class), new io.github.ecommerce.order_service.services.PricingService(mock(JdbcTemplate.class)), "ecommerce-bff, mobile-shop");
        var other = new Order(List.of(new OrderItem("P1", 1, BigDecimal.TEN)),
            PaymentMethodEnum.PIX, "other", null);
        other.bindIdentity();
        var legacy = new Order(List.of(new OrderItem("P1", 1, BigDecimal.TEN)),
            PaymentMethodEnum.PIX, "customer", null);
        when(repository.findById(other.getId())).thenReturn(Optional.of(other));
        when(repository.lockById(other.getId())).thenReturn(Optional.of(other));
        when(repository.findById(legacy.getId())).thenReturn(Optional.of(legacy));
        try {
            for (String clientId : List.of("ecommerce-bff", "mobile-shop")) {
                authenticate(clientId, "customer", false);
                assertThrows(NotFoundException.class, () -> service.findOrder(other.getId()));
                assertThrows(NotFoundException.class, () -> service.requestCancellation(other.getId()));
                assertThrows(NotFoundException.class, () -> service.findOrder(legacy.getId()));
            }
            legacy.bindIdentity();
            for (String clientId : List.of("ecommerce-bff", "mobile-shop")) {
                authenticate(clientId, "customer", false);
                assertEquals(legacy.getId(), service.findOrder(legacy.getId()).id());
                when(repository.findByIdentityBoundTrueAndCustomerId(eq("customer"), any(Pageable.class)))
                    .thenReturn(Page.empty());
                assertTrue(service.listOrders(0, 20).isEmpty());
            }
            authenticate("unlisted", "customer", false);
            assertThrows(NotFoundException.class, () -> service.findOrder(legacy.getId()));
            authenticate("mobile-shop", "mobile-shop", false);
            assertThrows(org.springframework.security.access.AccessDeniedException.class, () -> service.listOrders(0, 20));
            authenticate("operations", "operations", true);
            assertEquals(other.getId(), service.findOrder(other.getId()).id());
        } finally {
            SecurityContextHolder.clearContext();
        }
    }

    private void authenticate(String clientId, String subject, boolean admin) {
        var jwt = Jwt.withTokenValue("fixture").header("alg", "RS256").subject(subject).claim("client_id", clientId).build();
        SecurityContextHolder.getContext().setAuthentication(new JwtAuthenticationToken(jwt,
            admin ? List.of(new SimpleGrantedAuthority("SCOPE_orders.admin")) : List.of()));
    }
}
