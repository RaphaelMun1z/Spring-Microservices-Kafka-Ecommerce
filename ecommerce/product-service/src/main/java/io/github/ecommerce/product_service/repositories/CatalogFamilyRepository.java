package io.github.ecommerce.product_service.repositories;

import io.github.ecommerce.product_service.entities.CatalogFamily;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;

public interface CatalogFamilyRepository extends JpaRepository<CatalogFamily, String> {
    @Query("""
        select f from CatalogFamily f where exists (
            select p.productId from CatalogPrice p where p.familyId = f.id and p.active = true
        )
        """)
    Page<CatalogFamily> findAvailable(Pageable pageable);
}
