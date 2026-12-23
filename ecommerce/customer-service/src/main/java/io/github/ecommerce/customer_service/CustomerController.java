package io.github.ecommerce.customer_service;

import jakarta.validation.Valid;
import jakarta.validation.constraints.*;
import java.time.Instant;
import java.util.Arrays;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Collectors;
import org.springframework.data.web.PagedModel;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpStatus;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.server.ResponseStatusException;

@RestController
@RequestMapping("/api/customers/me")
class CustomerController {
    private final CustomerService customers;
    private final Set<String> customerClients;

    CustomerController(CustomerService customers,
        @Value("${CUSTOMER_OIDC_CLIENT_ID:${BFF_CLIENT_ID:ecommerce-bff}},${CUSTOMER_OIDC_ADDITIONAL_CLIENT_IDS:}") String customerClientIds) {
        this.customers = customers;
        this.customerClients = Arrays.stream(customerClientIds.split(","))
            .map(String::strip).filter(id -> !id.isEmpty()).collect(Collectors.toUnmodifiableSet());
        if (customerClients.isEmpty()) {
            throw new IllegalArgumentException("Ao menos um cliente OAuth de comprador deve ser configurado.");
        }
    }

    @GetMapping
    ProfileResponse profile(@AuthenticationPrincipal Jwt jwt) {
        return ProfileResponse.from(customers.profile(subject(jwt)));
    }

    @PutMapping
    ProfileResponse profile(@AuthenticationPrincipal Jwt jwt, @Valid @RequestBody ProfileRequest body) {
        return ProfileResponse.from(customers.saveProfile(subject(jwt), body));
    }

    @GetMapping("/addresses")
    PagedModel<AddressResponse> addresses(@AuthenticationPrincipal Jwt jwt,
            @RequestParam(defaultValue = "0") int page, @RequestParam(defaultValue = "20") int size) {
        return new PagedModel<>(customers.list(subject(jwt), page, size).map(AddressResponse::from));
    }

    @GetMapping("/addresses/{id}")
    AddressResponse address(@AuthenticationPrincipal Jwt jwt, @PathVariable UUID id) {
        return AddressResponse.from(customers.address(subject(jwt), id));
    }

    @PostMapping("/addresses")
    @ResponseStatus(HttpStatus.CREATED)
    AddressResponse add(@AuthenticationPrincipal Jwt jwt, @Valid @RequestBody AddressRequest body) {
        return AddressResponse.from(customers.add(subject(jwt), body));
    }

    @PutMapping("/addresses/{id}")
    AddressResponse update(@AuthenticationPrincipal Jwt jwt, @PathVariable UUID id, @Valid @RequestBody AddressRequest body) {
        return AddressResponse.from(customers.update(subject(jwt), id, body));
    }

    @PostMapping("/addresses/{id}/archive")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    void archive(@AuthenticationPrincipal Jwt jwt, @PathVariable UUID id) {
        customers.archive(subject(jwt), id);
    }

    private String subject(Jwt jwt) {
        String clientId = jwt == null ? null : jwt.getClaimAsString("client_id");
        if (jwt == null || jwt.getSubject() == null || jwt.getSubject().isBlank() ||
                jwt.getSubject().length() > 255 ||
                clientId == null || !customerClients.contains(clientId) ||
                clientId.equals(jwt.getSubject())) {
            throw new ResponseStatusException(HttpStatus.UNAUTHORIZED);
        }
        return jwt.getSubject();
    }

    record ProfileRequest(@NotBlank @Size(max = 160) String displayName, @Size(max = 40) String phone) {}

    record ProfileResponse(String subject, String displayName, String phone, Instant updatedAt) {
        static ProfileResponse from(CustomerProfile p) {
            return new ProfileResponse(p.subject, p.displayName, p.phone, p.updatedAt);
        }
    }

    record AddressRequest(
        @NotBlank @Size(max = 80) String label,
        @NotNull CustomerAddress.Purpose purpose,
        @NotBlank @Size(max = 160) String recipient,
        @NotBlank @Size(max = 200) String street,
        @NotBlank @Size(max = 40) String number,
        @Size(max = 160) String complement,
        @Size(max = 120) String district,
        @NotBlank @Size(max = 120) String city,
        @NotBlank @Size(max = 120) String region,
        @NotBlank @Size(max = 24) String postalCode,
        @NotBlank @Pattern(regexp = "(?i)BR") String countryCode,
        Boolean defaultShipping,
        Boolean defaultBilling) {
        AddressRequest(String label, CustomerAddress.Purpose purpose, String recipient, String street, String number,
            String complement, String district, String city, String region, String postalCode, String countryCode) {
            this(label, purpose, recipient, street, number, complement, district, city, region, postalCode, countryCode,
                null, null);
        }
    }

    record AddressResponse(UUID id, String label, CustomerAddress.Purpose purpose, String recipient,
        String street, String number, String complement, String district, String city, String region,
        String postalCode, String countryCode, Instant updatedAt, boolean defaultShipping, boolean defaultBilling) {
        static AddressResponse from(CustomerAddress a) {
            return new AddressResponse(a.id, a.label, a.purpose, a.recipient, a.street, a.number,
                a.complement, a.district, a.city, a.region, a.postalCode, a.countryCode, a.updatedAt,
                a.defaultShipping, a.defaultBilling);
        }
    }
}
