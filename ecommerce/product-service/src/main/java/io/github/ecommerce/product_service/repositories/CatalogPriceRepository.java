package io.github.ecommerce.product_service.repositories;

import io.github.ecommerce.product_service.entities.CatalogPrice;
import java.util.Collection;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;

public interface CatalogPriceRepository extends JpaRepository<CatalogPrice, String> {
    boolean existsByFamilyIdAndActiveTrue(String familyId);
    Page<CatalogPrice> findByFamilyIdAndActiveTrue(String familyId, Pageable pageable);
    Page<CatalogPrice> findByFamilyId(String familyId, Pageable pageable);
    Page<CatalogPrice> findByActiveTrueAndNameContainingIgnoreCase(String name, Pageable pageable);
    Page<CatalogPrice> findByNameContainingIgnoreCase(String name, Pageable pageable);
    @Query(value = """
        select distinct p from CatalogPrice p left join p.additionalCategoryIds category
        where (p.categoryId in :categoryIds or category in :categoryIds)
          and (:includeInactive = true or p.active = true)
          and locate(lower(:search), lower(p.name)) > 0
        """, countQuery = """
        select count(distinct p.productId) from CatalogPrice p left join p.additionalCategoryIds category
        where (p.categoryId in :categoryIds or category in :categoryIds)
          and (:includeInactive = true or p.active = true)
          and locate(lower(:search), lower(p.name)) > 0
        """)
    Page<CatalogPrice> findInCategories(@Param("categoryIds") Collection<String> categoryIds,
        @Param("search") String search, @Param("includeInactive") boolean includeInactive, Pageable pageable);
}
