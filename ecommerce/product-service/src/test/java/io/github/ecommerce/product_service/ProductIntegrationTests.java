package io.github.ecommerce.product_service;

import io.github.ecommerce.product_service.services.CatalogService;
import io.github.ecommerce.product_service.exceptions.models.NotFoundException;
import io.github.ecommerce.product_service.exceptions.models.BusinessException;
import java.math.BigDecimal;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import static org.junit.jupiter.api.Assertions.*;

@EnabledIfEnvironmentVariable(named = "RUN_POSTGRES_TESTS", matches = "true")
@SpringBootTest(properties = {
    "spring.datasource.url=${TEST_DATABASE_URL}",
    "spring.datasource.username=${TEST_DATABASE_USERNAME}",
    "spring.datasource.password=${TEST_DATABASE_PASSWORD}"
})
class ProductIntegrationTests {
    @Autowired CatalogService catalog;
    @Autowired JdbcTemplate jdbc;

    @Test
    void categorizesExistingProductsWithoutChangingTheirPriceOrVisibilityRules() {
        assertEquals(Boolean.TRUE, jdbc.queryForObject("select to_regclass('catalog_import') is null", Boolean.class));
        String category = UUID.randomUUID().toString();
        String product = UUID.randomUUID().toString();
        catalog.save(product, "Fixture", null, BigDecimal.TEN, true);
        assertNull(catalog.findActive(product).getCategoryId());
        catalog.saveCategory(category, "Fixture category");
        catalog.assignCategory(product, category);
        assertEquals(1, catalog.list("", 0, 20, false, category).getTotalElements());
        catalog.save(product, "Updated", null, BigDecimal.TEN, false);
        assertEquals(0, catalog.list("", 0, 20, false, category).getTotalElements());
        assertEquals(category, catalog.list("", 0, 20, true, category).getContent().getFirst().getCategoryId());
        assertEquals(new BigDecimal("10.00"), catalog.list("", 0, 20, true, category).getContent().getFirst().getUnitPrice());
        catalog.assignCategory(product, null);
        assertEquals(0, catalog.list("", 0, 20, true, category).getTotalElements());
    }

    @Test
    void quotesOnlyActiveProductsAndPreservesDecimalValues() {
        String product = UUID.randomUUID().toString();
        catalog.save(product, "Fixture", null, new BigDecimal("12.34"), true);
        assertEquals(new BigDecimal("12.34"), catalog.quote(List.of(product, product)).getFirst().getUnitPrice());
        assertThrows(NotFoundException.class, () -> catalog.quote(List.of(product, "missing")));
        assertThrows(BusinessException.class, () -> catalog.list("", 0, 101, false));
        catalog.deactivate(product);
        catalog.deactivate(product);
        assertThrows(NotFoundException.class, () -> catalog.quote(List.of(product)));
        assertThrows(NotFoundException.class, () -> catalog.assignCategory(product, "missing"));
    }
}
