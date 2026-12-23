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
            "Street", "1", null, null, "City", "Region", "12345", "BR");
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
}
