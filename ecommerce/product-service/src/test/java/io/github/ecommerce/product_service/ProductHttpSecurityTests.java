package io.github.ecommerce.product_service;

import io.github.ecommerce.product_service.config.SecurityConfig;
import io.github.ecommerce.product_service.controllers.CatalogController;
import io.github.ecommerce.product_service.controllers.CategoryController;
import io.github.ecommerce.product_service.controllers.FamilyController;
import io.github.ecommerce.product_service.entities.CatalogCategory;
import io.github.ecommerce.product_service.entities.CatalogPrice;
import io.github.ecommerce.product_service.entities.CatalogFamily;
import io.github.ecommerce.product_service.services.CatalogService;
import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;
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

@WebMvcTest({CatalogController.class, CategoryController.class, FamilyController.class})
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

    @Test
    void restrictsHierarchyAndMultipleCategoryAssignmentsToManagers() throws Exception {
        when(decoder.decode("buyer")).thenReturn(token("buyer", "orders.write"));
        when(decoder.decode("manager")).thenReturn(token("manager", "catalog.manage"));
        var product = new CatalogPrice("p", BigDecimal.ONE);
        product.assignCategories(List.of("child", "secondary"));
        var category = new CatalogCategory("child", "Child");
        category.assignParent("parent");
        when(catalog.assignCategories("p", List.of("child", "secondary"))).thenReturn(product);
        when(catalog.assignParent("child", "parent")).thenReturn(category);
        String categories = "{\"categoryIds\":[\"child\",\"secondary\"]}";
        String parent = "{\"parentId\":\"parent\"}";
        for (String bearer : List.of("buyer", "manager")) {
            int expected = bearer.equals("manager") ? 200 : 403;
            mvc.perform(put("/api/products/p/categories").header("Authorization", "Bearer " + bearer)
                .contentType("application/json").content(categories)).andExpect(status().is(expected));
            mvc.perform(put("/api/categories/child/parent").header("Authorization", "Bearer " + bearer)
                .contentType("application/json").content(parent)).andExpect(status().is(expected));
        }
        verify(catalog).assignCategories("p", List.of("child", "secondary"));
        verify(catalog).assignParent("child", "parent");
    }

    @Test
    void permitsPublicFamilyReadButProtectsManagement() throws Exception {
        var family = new CatalogFamily("family", "Fixture", null);
        when(catalog.findFamily("family", false)).thenReturn(family);
        when(catalog.saveFamily("family", "Fixture", null)).thenReturn(family);
        when(decoder.decode("buyer")).thenReturn(token("buyer", "orders.write"));
        when(decoder.decode("manager")).thenReturn(token("manager", "catalog.manage"));
        mvc.perform(get("/api/product-families/family")).andExpect(status().isOk());
        mvc.perform(get("/api/product-families/admin/list").header("Authorization", "Bearer buyer"))
            .andExpect(status().isForbidden());
        String body = "{\"name\":\"Fixture\"}";
        mvc.perform(put("/api/product-families/family").header("Authorization", "Bearer buyer")
            .contentType("application/json").content(body)).andExpect(status().isForbidden());
        mvc.perform(put("/api/product-families/family").header("Authorization", "Bearer manager")
            .contentType("application/json").content(body)).andExpect(status().isOk());
        verify(catalog).saveFamily("family", "Fixture", null);
    }

    private Jwt token(String value, String scope) {
        return Jwt.withTokenValue(value).header("alg", "RS256").subject(value)
            .claim("scope", scope).issuedAt(Instant.now()).expiresAt(Instant.now().plusSeconds(120)).build();
    }
}
