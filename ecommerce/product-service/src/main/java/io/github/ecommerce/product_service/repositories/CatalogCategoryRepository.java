package io.github.ecommerce.product_service.repositories;

import io.github.ecommerce.product_service.entities.CatalogCategory;
import org.springframework.data.jpa.repository.JpaRepository;

public interface CatalogCategoryRepository extends JpaRepository<CatalogCategory, String> {}
