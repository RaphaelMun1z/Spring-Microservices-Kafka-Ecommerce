package io.github.ecommerce.order_service.repositories;

import io.github.ecommerce.order_service.entities.Order;
import jakarta.persistence.LockModeType;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import java.util.Optional;

public interface OrderRepository extends JpaRepository<Order, String> {
    Optional<Order> findByIdentityBoundAndCustomerIdAndIdempotencyKey(
        boolean identityBound, String customerId, String idempotencyKey);
    Page<Order> findByIdentityBoundTrueAndCustomerId(String customerId, Pageable pageable);

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select o from PurchaseOrder o where o.id = :id")
    Optional<Order> lockById(@Param("id") String id);
}
