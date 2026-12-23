package io.github.ecommerce.customer_service;

import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.web.server.ResponseStatusException;
import static org.junit.jupiter.api.Assertions.*;

@EnabledIfEnvironmentVariable(named = "RUN_POSTGRES_TESTS", matches = "true")
@SpringBootTest(properties = {
    "spring.datasource.url=${TEST_DATABASE_URL}",
    "spring.datasource.username=${TEST_DATABASE_USERNAME}",
    "spring.datasource.password=${TEST_DATABASE_PASSWORD}"
})
class CustomerIntegrationTests {
    @Autowired CustomerService customers;

    @Test
    void persistsProfileAndIsolatesAddressesBySubject() {
        String subject = UUID.randomUUID().toString();
        String other = UUID.randomUUID().toString();
        assertEquals(404, assertThrows(ResponseStatusException.class, () -> customers.profile(subject)).getStatusCode().value());
        customers.saveProfile(subject, new CustomerController.ProfileRequest("Fixture", null));
        customers.saveProfile(subject, new CustomerController.ProfileRequest("Fixture updated", "123"));
        assertEquals("Fixture updated", customers.profile(subject).displayName);
        customers.saveProfile(other, new CustomerController.ProfileRequest("Other", null));
        var request = new CustomerController.AddressRequest("Home", CustomerAddress.Purpose.BOTH, "Fixture",
            "Street", "1", null, null, "São Paulo", "SP", "01000-000", "BR");
        var address = customers.add(subject, request);
        assertEquals(1, customers.list(subject, 0, 20).getTotalElements());
        assertEquals(0, customers.list(other, 0, 20).getTotalElements());
        assertEquals(404, assertThrows(ResponseStatusException.class, () -> customers.address(other, address.id)).getStatusCode().value());
        assertEquals(404, assertThrows(ResponseStatusException.class, () -> customers.update(other, address.id, request)).getStatusCode().value());
        assertEquals(404, assertThrows(ResponseStatusException.class, () -> customers.archive(other, address.id)).getStatusCode().value());
        customers.archive(subject, address.id);
        customers.archive(subject, address.id);
        assertEquals(0, customers.list(subject, 0, 20).getTotalElements());
        assertEquals(404, assertThrows(ResponseStatusException.class, () -> customers.address(subject, address.id)).getStatusCode().value());
    }

    @Test
    void limitsActiveAddressesAndReplacesDefaultsWithinTheSameOwner() {
        String subject = UUID.randomUUID().toString();
        String other = UUID.randomUUID().toString();
        customers.saveProfile(subject, new CustomerController.ProfileRequest("Fixture", null));
        customers.saveProfile(other, new CustomerController.ProfileRequest("Other", null));
        var both = addressRequest(CustomerAddress.Purpose.BOTH, true, true, "sp", "01000000", "br");
        var first = customers.add(subject, both);
        var foreign = customers.add(other, both);
        assertEquals("SP", first.region);
        assertEquals("01000-000", first.postalCode);
        assertEquals("BR", first.countryCode);
        var shipping = customers.add(subject, addressRequest(CustomerAddress.Purpose.SHIPPING, true, null, "SP", "01000-000", "BR"));
        var billing = customers.add(subject, addressRequest(CustomerAddress.Purpose.BILLING, null, true, "SP", "01000-000", "BR"));
        assertFalse(customers.address(subject, first.id).defaultShipping);
        assertFalse(customers.address(subject, first.id).defaultBilling);
        assertTrue(customers.address(subject, shipping.id).defaultShipping);
        assertTrue(customers.address(subject, billing.id).defaultBilling);
        assertTrue(customers.address(other, foreign.id).defaultShipping);
        assertTrue(customers.address(other, foreign.id).defaultBilling);
        assertEquals(409, assertThrows(ResponseStatusException.class, () -> customers.add(subject, both)).getStatusCode().value());
        customers.update(subject, shipping.id, addressRequest(CustomerAddress.Purpose.SHIPPING, null, null, "SP", "01000-000", "BR"));
        assertTrue(customers.address(subject, shipping.id).defaultShipping);
        customers.update(subject, shipping.id, addressRequest(CustomerAddress.Purpose.BILLING, null, null, "SP", "01000-000", "BR"));
        assertFalse(customers.address(subject, shipping.id).defaultShipping);
        customers.archive(subject, billing.id);
        var replacement = customers.add(subject, both);
        assertTrue(replacement.defaultShipping);
        assertTrue(replacement.defaultBilling);
        assertEquals(3, customers.list(subject, 0, 20).getTotalElements());
    }

    @Test
    void rejectsForeignAddressesInvalidCepAndIncompatibleDefaults() {
        String subject = UUID.randomUUID().toString();
        customers.saveProfile(subject, new CustomerController.ProfileRequest("Fixture", null));
        for (var invalid : java.util.List.of(
            addressRequest(CustomerAddress.Purpose.BOTH, null, null, "SP", "01000-000", "US"),
            addressRequest(CustomerAddress.Purpose.BOTH, null, null, "XX", "01000-000", "BR"),
            addressRequest(CustomerAddress.Purpose.BOTH, null, null, "SP", "12345", "BR"),
            addressRequest(CustomerAddress.Purpose.BILLING, true, null, "SP", "01000-000", "BR"))) {
            assertEquals(400, assertThrows(ResponseStatusException.class, () -> customers.add(subject, invalid)).getStatusCode().value());
        }
        assertEquals(0, customers.list(subject, 0, 20).getTotalElements());
    }

    private CustomerController.AddressRequest addressRequest(CustomerAddress.Purpose purpose, Boolean shipping, Boolean billing,
        String region, String cep, String country) {
        return new CustomerController.AddressRequest("Home", purpose, "Fixture", "Street", "1", null, null,
            "São Paulo", region, cep, country, shipping, billing);
    }
}
