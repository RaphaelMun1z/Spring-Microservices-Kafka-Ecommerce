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

@WebMvcTest(OrderController.class)
@Import(SecurityConfig.class)
@ActiveProfiles("dev")
class OrderHttpSecurityTests {
    @Autowired MockMvc mvc;
    @MockitoBean JwtDecoder decoder;
    @MockitoBean OrderService orders;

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

    private Jwt token(String value, String scope) {
        return Jwt.withTokenValue(value).header("alg", "RS256").subject("customer")
            .claim("scope", scope).issuedAt(Instant.now()).expiresAt(Instant.now().plusSeconds(120)).build();
    }
}
