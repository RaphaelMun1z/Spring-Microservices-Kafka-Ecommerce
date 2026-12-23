package io.github.ecommerce.order_service;

import io.github.ecommerce.order_service.config.SecurityConfig;
import io.github.ecommerce.order_service.controllers.OrderController;
import io.github.ecommerce.order_service.services.OrderService;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.webmvc.test.autoconfigure.WebMvcTest;
import org.springframework.context.annotation.Import;
import org.springframework.security.oauth2.jwt.BadJwtException;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.security.oauth2.jwt.JwtDecoder;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import java.time.Instant;
import static org.mockito.Mockito.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@WebMvcTest({OrderController.class, io.github.ecommerce.order_service.controllers.DiscountController.class,
    io.github.ecommerce.order_service.controllers.RevenueController.class})
@Import(SecurityConfig.class)
@ActiveProfiles("dev")
class OrderHttpSecurityTests {
    @Autowired MockMvc mvc;
    @MockitoBean JwtDecoder decoder;
    @MockitoBean OrderService orders;
    @MockitoBean io.github.ecommerce.order_service.services.PricingService pricing;
    @MockitoBean io.github.ecommerce.order_service.services.RevenueService revenue;

    @Test
    void rejectsAnonymousInvalidAndInsufficientScopes() throws Exception {
        when(decoder.decode("invalid")).thenThrow(new BadJwtException("invalid"));
        when(decoder.decode("reader")).thenReturn(token("reader", "orders.read"));
        mvc.perform(get("/api/orders/123")).andExpect(status().isUnauthorized());
        mvc.perform(get("/api/orders/123").header("Authorization", "Bearer invalid"))
            .andExpect(status().isUnauthorized());
        mvc.perform(post("/api/orders/123/cancel").header("Authorization", "Bearer reader"))
            .andExpect(status().isForbidden());
        mvc.perform(get("/api/orders/instance").header("Authorization", "Bearer reader"))
            .andExpect(status().isForbidden());
        mvc.perform(get("/api/orders/123").header("Authorization", "Bearer reader"))
            .andExpect(status().isOk());
        verify(orders).findOrder("123");
        verifyNoMoreInteractions(orders);
    }

    @Test
    void requiresCatalogScopeForDiscountAdministrationAndWriterForQuote() throws Exception {
        when(decoder.decode("reader")).thenReturn(token("reader", "orders.read"));
        when(decoder.decode("writer")).thenReturn(token("writer", "orders.write"));
        when(decoder.decode("catalog")).thenReturn(token("catalog", "catalog.manage"));
        mvc.perform(get("/api/orders/admin/discounts")).andExpect(status().isUnauthorized());
        mvc.perform(get("/api/orders/admin/discounts").header("Authorization", "Bearer writer"))
            .andExpect(status().isForbidden());
        mvc.perform(post("/api/orders/admin/discounts/x/deactivate").header("Authorization", "Bearer writer"))
            .andExpect(status().isForbidden());
        mvc.perform(post("/api/orders/admin/discounts/x/deactivate").header("Authorization", "Bearer catalog"))
            .andExpect(status().isNoContent());
        verify(pricing).deactivate("x");
        mvc.perform(post("/api/orders/quote").header("Authorization", "Bearer reader"))
            .andExpect(status().isForbidden());
        mvc.perform(post("/api/orders/quote").header("Authorization", "Bearer writer")
            .contentType("application/json").content("{\"items\":[{\"productId\":\"p\",\"quantity\":1}],\"paymentMethod\":\"PIX\"}"))
            .andExpect(status().isOk());
        verify(orders).quote(any());
    }

    @Test
    void requiresFinanceScopeForRevenueReports() throws Exception {
        when(decoder.decode("catalog")).thenReturn(token("catalog", "catalog.manage"));
        when(decoder.decode("finance")).thenReturn(token("finance", "payment.manage"));
        String path = "/api/orders/admin/revenue/mei-report?year=2026&openedOn=2026-01-01";
        mvc.perform(get(path)).andExpect(status().isUnauthorized());
        mvc.perform(get(path).header("Authorization", "Bearer catalog")).andExpect(status().isForbidden());
        mvc.perform(get(path).header("Authorization", "Bearer finance")).andExpect(status().isOk());
        verify(revenue).report(2026, java.time.LocalDate.of(2026, 1, 1));
    }

    private Jwt token(String value, String scope) {
        return Jwt.withTokenValue(value).header("alg", "RS256").subject("customer")
            .claim("scope", scope).issuedAt(Instant.now()).expiresAt(Instant.now().plusSeconds(120)).build();
    }
}
