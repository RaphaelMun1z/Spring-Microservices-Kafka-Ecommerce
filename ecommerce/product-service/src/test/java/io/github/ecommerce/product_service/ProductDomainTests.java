package io.github.ecommerce.product_service;

import io.github.ecommerce.product_service.entities.CatalogPrice;
import io.github.ecommerce.product_service.entities.CatalogCategory;
import io.github.ecommerce.product_service.exceptions.models.BusinessException;
import java.math.BigDecimal;
import io.github.ecommerce.product_service.services.CatalogService;
import io.github.ecommerce.product_service.repositories.CatalogPriceRepository;
import io.github.ecommerce.product_service.repositories.CatalogCategoryRepository;
import io.github.ecommerce.product_service.exceptions.models.NotFoundException;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import java.util.List;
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
        var catalog = new CatalogService(products, jdbc, categories);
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
}
