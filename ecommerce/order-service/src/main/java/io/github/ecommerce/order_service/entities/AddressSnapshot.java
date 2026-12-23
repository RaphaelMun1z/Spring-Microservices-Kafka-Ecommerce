package io.github.ecommerce.order_service.entities;

import jakarta.persistence.Column;
import jakarta.persistence.Embeddable;
import java.util.UUID;

@Embeddable
public record AddressSnapshot(
    @Column(nullable = false) UUID addressId,
    @Column(nullable = false, length = 160) String recipient,
    @Column(nullable = false, length = 200) String street,
    @Column(nullable = false, length = 40) String number,
    @Column(length = 160) String complement,
    @Column(length = 120) String district,
    @Column(nullable = false, length = 120) String city,
    @Column(nullable = false, length = 120) String region,
    @Column(nullable = false, length = 24) String postalCode,
    @Column(nullable = false, length = 2) String countryCode
) {}
