package io.github.ecommerce.customer_service;

import jakarta.persistence.*;
import java.time.Instant;
import java.util.Locale;
import java.util.Set;
import java.util.UUID;
import org.springframework.http.HttpStatus;
import org.springframework.web.server.ResponseStatusException;

@Entity
@Table(name = "customer_addresses")
class CustomerAddress {
    private static final Set<String> BRAZILIAN_STATES = Set.of("AC", "AL", "AP", "AM", "BA", "CE", "DF", "ES", "GO",
        "MA", "MT", "MS", "MG", "PA", "PB", "PR", "PE", "PI", "RJ", "RN", "RS", "RO", "RR", "SC", "SP", "SE", "TO");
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
    boolean defaultShipping;
    @Column(nullable = false)
    boolean defaultBilling;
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
        String normalizedRegion = request.region().strip().toUpperCase(Locale.ROOT);
        String cep = request.postalCode().strip();
        if (!"BR".equalsIgnoreCase(request.countryCode()) || !BRAZILIAN_STATES.contains(normalizedRegion) ||
            !cep.matches("[0-9]{5}-?[0-9]{3}")) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Informe um endereço brasileiro com UF e CEP válidos.");
        }
        label = request.label().strip();
        purpose = request.purpose();
        recipient = request.recipient().strip();
        street = request.street().strip();
        number = request.number().strip();
        complement = request.complement();
        district = request.district();
        city = request.city().strip();
        region = normalizedRegion;
        postalCode = cep.replace("-", "");
        postalCode = postalCode.substring(0, 5) + "-" + postalCode.substring(5);
        countryCode = "BR";
        if (purpose == Purpose.BILLING) defaultShipping = false;
        if (purpose == Purpose.SHIPPING) defaultBilling = false;
        updatedAt = Instant.now();
    }

    void archive() {
        active = false;
        defaultShipping = false;
        defaultBilling = false;
        updatedAt = Instant.now();
    }
}
