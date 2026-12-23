package io.github.ecommerce.customer_service;

import org.springframework.data.jpa.repository.JpaRepository;

interface CustomerProfileRepository extends JpaRepository<CustomerProfile, String> {}
