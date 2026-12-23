package io.github.ecommerce.customer_service;

import io.github.ecommerce.customer_service.config.SecurityConfig;
import java.time.Instant;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.webmvc.test.autoconfigure.WebMvcTest;
import org.springframework.context.annotation.Import;
import org.springframework.http.HttpStatus;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.security.oauth2.jwt.JwtDecoder;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.web.server.ResponseStatusException;
import static org.mockito.Mockito.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

@WebMvcTest(controllers = CustomerController.class, properties = {
    "BFF_CLIENT_ID=custom-web", "CUSTOMER_OIDC_ADDITIONAL_CLIENT_IDS=mobile-shop, partner-shop"
})
@Import(SecurityConfig.class)
class CustomerHttpSecurityTests {
    @Autowired MockMvc mvc;
    @MockitoBean JwtDecoder decoder;
    @MockitoBean CustomerService customers;

    @Test
    void authorizedClientsShareOnlyTheVerifiedSubjectsData() throws Exception {
        var profile = new CustomerProfile("buyer");
        profile.update(new CustomerController.ProfileRequest("Fixture", null));
        when(customers.profile("buyer")).thenReturn(profile);
        for (String clientId : new String[]{"custom-web", "mobile-shop", "partner-shop"}) {
            when(decoder.decode(clientId)).thenReturn(jwt(clientId, clientId, "buyer", "customers.read"));
            mvc.perform(get("/api/customers/me").header("Authorization", "Bearer " + clientId))
                .andExpect(status().isOk()).andExpect(jsonPath("$.subject").value("buyer"));
        }
        verify(customers, times(3)).profile("buyer");

        UUID addressId = UUID.randomUUID();
        when(decoder.decode("other")).thenReturn(jwt("other", "mobile-shop", "other-buyer", "customers.read"));
        when(customers.address("other-buyer", addressId))
            .thenThrow(new ResponseStatusException(HttpStatus.NOT_FOUND));
        mvc.perform(get("/api/customers/me/addresses/" + addressId).header("Authorization", "Bearer other"))
            .andExpect(status().isNotFound());
        verify(customers).address("other-buyer", addressId);
    }

    @Test
    void deniesUnknownClientsMachineIdentitiesAndMissingScopes() throws Exception {
        when(decoder.decode("unknown")).thenReturn(jwt("unknown", "ecommerce-bff", "buyer", "customers.read"));
        when(decoder.decode("machine")).thenReturn(jwt("machine", "mobile-shop", "mobile-shop", "customers.read"));
        when(decoder.decode("reader")).thenReturn(jwt("reader", "mobile-shop", "buyer", "customers.read"));
        mvc.perform(get("/api/customers/me").header("Authorization", "Bearer unknown"))
            .andExpect(status().isUnauthorized());
        mvc.perform(get("/api/customers/me").header("Authorization", "Bearer machine"))
            .andExpect(status().isUnauthorized());
        mvc.perform(put("/api/customers/me").header("Authorization", "Bearer reader")
                .contentType("application/json").content("{\"displayName\":\"Fixture\"}"))
            .andExpect(status().isForbidden());
        mvc.perform(get("/api/customers/me")).andExpect(status().isUnauthorized());
        verifyNoInteractions(customers);
    }

    private Jwt jwt(String value, String clientId, String subject, String scope) {
        return Jwt.withTokenValue(value).header("alg", "RS256").subject(subject).claim("client_id", clientId)
            .claim("scope", scope).issuedAt(Instant.now()).expiresAt(Instant.now().plusSeconds(120)).build();
    }
}
