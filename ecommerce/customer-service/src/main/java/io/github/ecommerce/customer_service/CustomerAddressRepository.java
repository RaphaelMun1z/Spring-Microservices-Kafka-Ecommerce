package io.github.ecommerce.customer_service;

import java.util.Optional;
import java.util.UUID;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;

interface CustomerAddressRepository extends JpaRepository<CustomerAddress, UUID> {
    Optional<CustomerAddress> findByIdAndSubject(UUID id, String subject);
    Page<CustomerAddress> findBySubjectAndActiveTrue(String subject, Pageable pageable);
    long countBySubjectAndActiveTrue(String subject);
    Optional<CustomerAddress> findBySubjectAndDefaultShippingTrue(String subject);
    Optional<CustomerAddress> findBySubjectAndDefaultBillingTrue(String subject);
}
