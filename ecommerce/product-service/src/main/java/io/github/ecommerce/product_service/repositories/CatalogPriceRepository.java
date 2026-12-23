package io.github.ecommerce.product_service.repositories;

import io.github.ecommerce.product_service.entities.CatalogPrice;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;

public interface CatalogPriceRepository extends JpaRepository<CatalogPrice, String> {
    Page<CatalogPrice> findByActiveTrueAndNameContainingIgnoreCase(String name, Pageable pageable);
    Page<CatalogPrice> findByNameContainingIgnoreCase(String name, Pageable pageable);
    Page<CatalogPrice> findByCategoryIdAndActiveTrueAndNameContainingIgnoreCase(String categoryId, String name, Pageable pageable);
    Page<CatalogPrice> findByCategoryIdAndNameContainingIgnoreCase(String categoryId, String name, Pageable pageable);
}
