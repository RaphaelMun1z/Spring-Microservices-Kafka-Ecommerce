package io.github.ecommerce.customer_service;

import jakarta.persistence.*;
import java.time.Instant;
import java.util.UUID;

@Entity
@Table(name = "customer_addresses")
class CustomerAddress {
    @Id
    UUID id;
    @Column(nullable = false, length = 255)
    String subject;
    @Column(nullable = false, length = 80)
    String label;
    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 20)
    Purpose purpose;
    @Column(nullable = false, length = 160)
    String recipient;
    @Column(nullable = false, length = 200)
    String street;
    @Column(nullable = false, length = 40)
    String number;
    @Column(length = 160)
    String complement;
    @Column(length = 120)
    String district;
    @Column(nullable = false, length = 120)
    String city;
    @Column(nullable = false, length = 120)
    String region;
    @Column(nullable = false, length = 24)
    String postalCode;
    @Column(nullable = false, length = 2)
    String countryCode;
    @Column(nullable = false)
    boolean active;
    @Column(nullable = false)
    Instant updatedAt;

    enum Purpose { SHIPPING, BILLING, BOTH }

    protected CustomerAddress() {}

    CustomerAddress(String subject) {
        this.id = UUID.randomUUID();
        this.subject = subject;
        this.active = true;
    }

    void update(CustomerController.AddressRequest request) {
        label = request.label().strip();
        purpose = request.purpose();
        recipient = request.recipient().strip();
        street = request.street().strip();
        number = request.number().strip();
        complement = request.complement();
        district = request.district();
        city = request.city().strip();
        region = request.region().strip();
        postalCode = request.postalCode().strip();
        countryCode = request.countryCode();
        updatedAt = Instant.now();
    }

    void archive() {
        active = false;
        updatedAt = Instant.now();
    }
}
