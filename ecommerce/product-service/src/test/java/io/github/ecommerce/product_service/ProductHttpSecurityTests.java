package io.github.ecommerce.product_service;

import io.github.ecommerce.product_service.config.SecurityConfig;
import io.github.ecommerce.product_service.controllers.CatalogController;
import io.github.ecommerce.product_service.entities.CatalogPrice;
import io.github.ecommerce.product_service.services.CatalogService;
import java.math.BigDecimal;
import java.time.Instant;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.webmvc.test.autoconfigure.WebMvcTest;
import org.springframework.context.annotation.Import;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.security.oauth2.jwt.JwtDecoder;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import static org.mockito.Mockito.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@WebMvcTest(CatalogController.class)
@Import(SecurityConfig.class)
@ActiveProfiles("dev")
class ProductHttpSecurityTests {
    @Autowired MockMvc mvc;
    @MockitoBean JwtDecoder decoder;
    @MockitoBean CatalogService catalog;

    @Test
    void permitsPublicReadButRestrictsPriceAndActivationChanges() throws Exception {
        when(decoder.decode("buyer")).thenReturn(token("buyer", "orders.write"));
        when(decoder.decode("manager")).thenReturn(token("manager", "catalog.manage"));
        var product = new CatalogPrice("p", BigDecimal.ONE);
        when(catalog.findActive("p")).thenReturn(product);
        when(catalog.deactivate("p")).thenReturn(product);
        mvc.perform(get("/api/products/p")).andExpect(status().isOk());
        mvc.perform(post("/api/products/p/deactivate")).andExpect(status().isUnauthorized());
        mvc.perform(post("/api/products/p/deactivate").header("Authorization", "Bearer buyer"))
            .andExpect(status().isForbidden());
        mvc.perform(put("/api/products/p").header("Authorization", "Bearer buyer")
            .contentType("application/json").content("{\"name\":\"Product\",\"unitPrice\":1,\"active\":true}"))
            .andExpect(status().isForbidden());
        mvc.perform(get("/api/products/admin/list").header("Authorization", "Bearer buyer"))
            .andExpect(status().isForbidden());
        mvc.perform(post("/api/products/p/deactivate").header("Authorization", "Bearer manager"))
            .andExpect(status().isOk());
        verify(catalog).deactivate("p");
    }

    private Jwt token(String value, String scope) {
        return Jwt.withTokenValue(value).header("alg", "RS256").subject(value)
            .claim("scope", scope).issuedAt(Instant.now()).expiresAt(Instant.now().plusSeconds(120)).build();
    }
}
