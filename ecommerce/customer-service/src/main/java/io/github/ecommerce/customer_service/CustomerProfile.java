package io.github.ecommerce.customer_service;

import jakarta.persistence.*;
import java.time.Instant;

@Entity
@Table(name = "customer_profiles")
class CustomerProfile {
    @Id
    @Column(length = 255)
    String subject;
    @Column(nullable = false, length = 160)
    String displayName;
    @Column(length = 40)
    String phone;
    @Column(nullable = false)
    Instant updatedAt;

    protected CustomerProfile() {}

    CustomerProfile(String subject) {
        this.subject = subject;
    }

    void update(CustomerController.ProfileRequest request) {
        displayName = request.displayName().strip();
        phone = request.phone();
        updatedAt = Instant.now();
    }
}
