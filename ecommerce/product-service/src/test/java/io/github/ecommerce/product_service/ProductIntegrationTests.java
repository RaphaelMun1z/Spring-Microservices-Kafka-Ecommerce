package io.github.ecommerce.product_service;

import io.github.ecommerce.product_service.services.CatalogService;
import io.github.ecommerce.product_service.entities.SkuDetails;
import io.github.ecommerce.product_service.exceptions.models.NotFoundException;
import io.github.ecommerce.product_service.exceptions.models.BusinessException;
import java.math.BigDecimal;
import java.util.List;
import java.util.Map;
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

    @Test
    void supportsMultipleCategoriesAndHierarchicalSearchWithoutDuplicateProducts() {
        String root = UUID.randomUUID().toString();
        String child = UUID.randomUUID().toString();
        String secondary = UUID.randomUUID().toString();
        String product = UUID.randomUUID().toString();
        catalog.saveCategory(root, "Root");
        catalog.saveCategory(child, "Child");
        catalog.saveCategory(secondary, "Secondary");
        catalog.assignParent(child, root);
        catalog.assignParent(secondary, root);
        assertThrows(BusinessException.class, () -> catalog.assignParent(root, child));
        assertThrows(BusinessException.class, () -> catalog.assignParent(root, root));
        assertThrows(NotFoundException.class, () -> catalog.assignParent(child, "missing"));
        assertEquals(root, catalog.saveCategory(child, "Renamed").getParentId());

        catalog.save(product, "Fixture hierarchy", null, new BigDecimal("12.34"), true);
        var classified = catalog.assignCategories(product, List.of(child, secondary));
        assertEquals(child, classified.getCategoryId());
        assertEquals(List.of(child, secondary), classified.getCategoryIds());
        assertEquals(1, catalog.list("hierarchy", 0, 20, false, root).getTotalElements());
        assertEquals(1, catalog.list("", 0, 20, false, secondary).getTotalElements());
        assertEquals(0, catalog.list("%", 0, 20, false, root).getTotalElements());
        assertThrows(BusinessException.class, () -> catalog.assignCategories(product, List.of(child, child)));
        assertThrows(NotFoundException.class, () -> catalog.assignCategories(product, List.of(child, "missing")));
        assertEquals(new BigDecimal("12.34"), catalog.quote(List.of(product)).getFirst().getUnitPrice());

        catalog.assignParent(secondary, null);
        assertNull(catalog.assignParent(child, null).getParentId());
        assertEquals(0, catalog.list("", 0, 20, false, root).getTotalElements());
        catalog.assignCategory(product, secondary);
        assertEquals(List.of(secondary), catalog.findActive(product).getCategoryIds());
        assertEquals(0, catalog.list("", 0, 20, false, child).getTotalElements());
        catalog.assignCategories(product, List.of());
        assertTrue(catalog.findActive(product).getCategoryIds().isEmpty());
    }

    @Test
    void groupsIndividuallyPricedSkusAndPreservesPhysicalAndFiscalAttributes() {
        String family = "family-" + UUID.randomUUID();
        String first = "sku-" + UUID.randomUUID();
        String second = "sku-" + UUID.randomUUID();
        catalog.saveFamily(family, "Camiseta", "Família de fixture");
        assertThrows(NotFoundException.class, () -> catalog.findFamily(family, false));
        assertThrows(BusinessException.class, () -> catalog.save(family, "Invalid", null, BigDecimal.ONE, true));

        var details = new SkuDetails(family, "Fixture", 250, 300, 200, 30, "61091000", null,
            Map.of("Tamanho", "M", "Cor", "Azul"), List.of("https://example.invalid/azul.jpg"));
        var other = new SkuDetails(family, "Fixture", 275, 300, 200, 30, "61091000", null,
            Map.of("Tamanho", "G", "Cor", "Azul"), List.of());
        catalog.save(first, "Camiseta M", null, new BigDecimal("25.50"), true, details);
        catalog.save(second, "Camiseta G", null, new BigDecimal("30.00"), false, other);
        assertEquals(family, catalog.findFamily(family, false).getId());
        assertEquals(1, catalog.variants(family, 0, 20, false).getTotalElements());
        assertEquals(2, catalog.variants(family, 0, 20, true).getTotalElements());
        assertEquals(details, catalog.findActive(first).getSku());
        assertEquals(new BigDecimal("25.50"), catalog.quote(List.of(first)).getFirst().getUnitPrice());
        assertThrows(NotFoundException.class, () -> catalog.quote(List.of(family)));
        assertThrows(NotFoundException.class, () -> catalog.quote(List.of(second)));
        assertThrows(BusinessException.class, () -> catalog.saveFamily(first, "Invalid", null));

        catalog.save(first, "Camiseta M atualizada", null, new BigDecimal("26.00"), true);
        assertEquals(details, catalog.findActive(first).getSku());
        catalog.deactivate(first);
        assertThrows(NotFoundException.class, () -> catalog.findFamily(family, false));
        assertEquals(2, catalog.variants(family, 0, 20, true).getTotalElements());
    }
}
