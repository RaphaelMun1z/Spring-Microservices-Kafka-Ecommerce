package io.github.ecommerce.product_service;

import io.github.ecommerce.product_service.entities.CatalogPrice;
import io.github.ecommerce.product_service.entities.CatalogCategory;
import io.github.ecommerce.product_service.entities.SkuDetails;
import io.github.ecommerce.product_service.exceptions.models.BusinessException;
import java.math.BigDecimal;
import io.github.ecommerce.product_service.services.CatalogService;
import io.github.ecommerce.product_service.repositories.CatalogPriceRepository;
import io.github.ecommerce.product_service.repositories.CatalogCategoryRepository;
import io.github.ecommerce.product_service.repositories.CatalogFamilyRepository;
import io.github.ecommerce.product_service.exceptions.models.NotFoundException;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import java.util.List;
import java.util.Map;
import org.springframework.jdbc.core.JdbcTemplate;
import static org.mockito.Mockito.*;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class ProductDomainTests {
    @Test
    void emptyCatalogCanBeReadWithoutImportOrSeed() {
        var products = mock(CatalogPriceRepository.class);
        var categories = mock(CatalogCategoryRepository.class);
        var jdbc = mock(JdbcTemplate.class);
        var catalog = new CatalogService(products, jdbc, categories, mock(CatalogFamilyRepository.class));
        when(products.findByActiveTrueAndNameContainingIgnoreCase(eq(""), any(Pageable.class)))
            .thenReturn(Page.empty());
        when(categories.findAll(any(Pageable.class))).thenReturn(Page.empty());
        when(products.findAllById(any())).thenReturn(List.of());
        assertTrue(catalog.list("", 0, 20, false).isEmpty());
        assertTrue(catalog.categories(0, 20).isEmpty());
        assertThrows(NotFoundException.class, () -> catalog.quote(List.of("missing")));
        verifyNoInteractions(jdbc);
    }

    @Test
    void validatesPricesNamesAndCategory() {
        assertThrows(BusinessException.class, () -> new CatalogPrice("P1", new BigDecimal("1.001")));
        assertThrows(BusinessException.class, () -> new CatalogPrice("P1", BigDecimal.ZERO));
        assertThrows(BusinessException.class, () -> new CatalogPrice(" ", BigDecimal.ONE));
        assertThrows(BusinessException.class, () -> new CatalogCategory("category", " "));
        var product = new CatalogPrice("P1", new BigDecimal("12.34"));
        product.update(" Product ", null, new BigDecimal("2.5"), true);
        assertEquals("Product", product.getName());
        assertEquals(new BigDecimal("2.50"), product.getUnitPrice());
        product.deactivate();
        assertFalse(product.isActive());
    }

    @Test
    void validatesPhysicalMetadataAndNormalizesAttributeNames() {
        assertThrows(BusinessException.class, () -> new SkuDetails(null, null, -1, null, null, null,
            null, null, null, null));
        assertThrows(BusinessException.class, () -> new SkuDetails(null, null, null, null, null, null,
            "1234", null, null, null));
        assertThrows(BusinessException.class, () -> new SkuDetails(null, null, null, null, null, null,
            null, null, Map.of("Cor", "Azul", "cor", "Vermelho"), null));
        assertThrows(BusinessException.class, () -> new SkuDetails(null, null, null, null, null, null,
            null, null, null, List.of("file:///fixture")));
        var details = new SkuDetails(null, null, 100, 100, 100, 100, "61091000", null,
            Map.of(" Cor ", " Azul "), List.of("https://example.invalid/photo.jpg"));
        assertEquals(Map.of("cor", "Azul"), details.attributes());
    }
}
