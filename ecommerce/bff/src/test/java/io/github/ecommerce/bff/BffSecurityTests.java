package io.github.ecommerce.bff;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.security.oauth2.jwt.JwtDecoder;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.core.context.SecurityContextImpl;
import org.springframework.security.oauth2.client.authentication.OAuth2AuthenticationToken;
import org.springframework.security.oauth2.client.OAuth2AuthorizedClient;
import org.springframework.security.oauth2.client.OAuth2AuthorizedClientManager;
import org.springframework.security.oauth2.client.registration.ClientRegistrationRepository;
import org.springframework.security.oauth2.client.web.OAuth2AuthorizedClientRepository;
import org.springframework.security.oauth2.core.OAuth2AccessToken;
import org.springframework.security.oauth2.core.OAuth2RefreshToken;
import org.springframework.security.oauth2.core.OAuth2AuthorizationException;
import org.springframework.security.oauth2.core.OAuth2Error;
import org.springframework.security.oauth2.core.oidc.user.OidcUser;
import org.springframework.security.web.context.HttpSessionSecurityContextRepository;
import org.springframework.mock.web.MockHttpSession;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import java.time.Instant;
import java.util.List;
import static org.mockito.Mockito.when;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.hamcrest.Matchers.containsString;
import static org.hamcrest.Matchers.not;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;
import static org.junit.jupiter.api.Assertions.*;

@SpringBootTest(properties = {"bff.client-secret=local-test-fixture",
    "CUSTOMER_OIDC_ADDITIONAL_CLIENT_IDS=mobile-shop, partner-shop"})
@AutoConfigureMockMvc
class BffSecurityTests {
    @Autowired MockMvc mvc;
    @MockitoBean JwtDecoder decoder;
    @MockitoBean ProviderSession providerSession;
    @MockitoBean OAuth2AuthorizedClientManager manager;
    @Autowired OAuth2AuthorizedClientRepository clients;
    @Autowired ClientRegistrationRepository registrations;
    @Autowired BffProperties config;

    @Test
    void protectsOnlyMonitoringEndpointWithOperationsToken() throws Exception {
        when(decoder.decode("ops")).thenReturn(token("ops", "ops.read"));
        when(decoder.decode("customer")).thenReturn(token("customer", "customers.read"));
        mvc.perform(get("/actuator/prometheus")).andExpect(status().isUnauthorized());
        mvc.perform(get("/actuator/prometheus").header("Authorization", "Bearer customer"))
            .andExpect(status().isForbidden());
        mvc.perform(get("/actuator/prometheus").header("Authorization", "Bearer ops"))
            .andExpect(status().isOk());
        mvc.perform(get("/api/customers/me").header("Authorization", "Bearer ops"))
            .andExpect(status().isUnauthorized());
    }

    private Jwt token(String value, String scope) {
        return Jwt.withTokenValue(value).header("alg", "RS256").subject(value)
            .claim("scope", scope).issuedAt(Instant.now()).expiresAt(Instant.now().plusSeconds(120)).build();
    }

    @Test
    void exposesSessionAndCsrfWithoutTokens() throws Exception {
        mvc.perform(get("/bff/session"))
            .andExpect(status().isOk()).andExpect(jsonPath("$.authenticated").value(false))
            .andExpect(jsonPath("$.csrfToken").isNotEmpty()).andExpect(jsonPath("$.csrfHeader").value("X-CSRF-TOKEN"))
            .andExpect(jsonPath("$.accessToken").doesNotExist());
        mvc.perform(get("/api/orders")).andExpect(status().isUnauthorized());
        mvc.perform(get("/api/payments/orders/fixture/checkout")).andExpect(status().isUnauthorized());
        mvc.perform(post("/bff/consent").contentType("application/json").content("{}"))
            .andExpect(status().isForbidden());
        mvc.perform(post("/bff/logout")).andExpect(status().isForbidden());
    }

    @Test
    void startsConfidentialAuthorizationCodeWithPkceAndNonce() throws Exception {
        assertTrue(config.isCustomerClient("ecommerce-bff"));
        assertTrue(config.isCustomerClient("mobile-shop"));
        assertTrue(config.isCustomerClient("partner-shop"));
        assertFalse(config.isCustomerClient("unknown"));
        mvc.perform(get("/oauth2/authorization/ecommerce"))
            .andExpect(status().is3xxRedirection())
            .andExpect(header().string("Location", containsString("response_type=code")))
            .andExpect(header().string("Location", containsString("code_challenge_method=S256")))
            .andExpect(header().string("Location", containsString("state=")))
            .andExpect(header().string("Location", containsString("nonce=")))
            .andExpect(header().string("Location", containsString("audience=")))
            .andExpect(header().string("Location", not(containsString("local-test-fixture"))));
    }

    @Test
    void authenticatedBrowserCannotUseManagementRoutesEvenWithCsrf() throws Exception {
        var user = mock(OidcUser.class);
        when(user.getSubject()).thenReturn("buyer");
        when(user.getName()).thenReturn("buyer");
        when(providerSession.active(any(), eq(user))).thenReturn(true);
        var session = new MockHttpSession();
        // Deliberately include a privileged authority to prove the BFF has no administration proxy.
        var authentication = new OAuth2AuthenticationToken(user,
            List.of(new SimpleGrantedAuthority("SCOPE_catalog.manage")), "ecommerce");
        session.setAttribute(HttpSessionSecurityContextRepository.SPRING_SECURITY_CONTEXT_KEY,
            new SecurityContextImpl(authentication));
        var client = saveClient(session, authentication, Instant.now().plusSeconds(120));
        when(manager.authorize(any())).thenReturn(client);
        var body = mvc.perform(get("/bff/session").session(session))
            .andExpect(status().isOk()).andExpect(jsonPath("$.authenticated").value(true))
            .andReturn().getResponse().getContentAsString();
        String csrf = tools.jackson.databind.json.JsonMapper.builder().build().readTree(body).path("csrfToken").asString();
        mvc.perform(post("/bff/consent").session(session).header("X-CSRF-TOKEN", csrf)
            .contentType("application/json").content("{}")).andExpect(status().isBadRequest());
        mvc.perform(put("/api/products/fixture").session(session).header("X-CSRF-TOKEN", csrf)
            .contentType("application/json").content("{}")).andExpect(status().isForbidden());
        mvc.perform(post("/api/inventory/stock/fixture/adjustments").session(session).header("X-CSRF-TOKEN", csrf)
            .contentType("application/json").content("{}")).andExpect(status().isForbidden());
        mvc.perform(get("/api/products/admin/list").session(session)).andExpect(status().isForbidden());
        mvc.perform(post("/api/orders").session(session).contentType("application/json").content("{}"))
            .andExpect(status().isForbidden());
        mvc.perform(post("/api/payments/orders/fixture/checkout").session(session)
            .contentType("application/json").content("{}")).andExpect(status().isForbidden());
        mvc.perform(post("/api/payments/webhooks/mercado-pago").session(session)
            .header("X-CSRF-TOKEN", csrf)).andExpect(status().isForbidden());
        mvc.perform(post("/api/orders/fixture/refund").session(session)
            .header("X-CSRF-TOKEN", csrf)).andExpect(status().isForbidden());
    }

    @Test
    void missingOAuthClientClearsAuthenticationAndKeepsCsrfUsable() throws Exception {
        var session = authenticatedSession();
        var body = mvc.perform(get("/bff/session").session(session))
            .andExpect(status().isOk()).andExpect(jsonPath("$.authenticated").value(false))
            .andExpect(jsonPath("$.subject").doesNotExist()).andReturn().getResponse().getContentAsString();
        assertNull(session.getAttribute(HttpSessionSecurityContextRepository.SPRING_SECURITY_CONTEXT_KEY));
        verifyNoInteractions(manager);
        String csrf = tools.jackson.databind.json.JsonMapper.builder().build().readTree(body).path("csrfToken").asString();
        mvc.perform(post("/bff/consent").session(session).header("X-CSRF-TOKEN", csrf)
            .contentType("application/json").content("{}")).andExpect(status().isBadRequest());
        mvc.perform(get("/api/orders").session(session)).andExpect(status().isUnauthorized());
    }

    @Test
    void definitiveRefreshFailureClearsOAuthClientAndSessionState() throws Exception {
        var session = authenticatedSession();
        var authentication = authentication(session);
        saveClient(session, authentication, Instant.now().minusSeconds(1));
        when(manager.authorize(any())).thenThrow(new OAuth2AuthorizationException(new OAuth2Error("invalid_grant")));
        mvc.perform(get("/api/orders").session(session)).andExpect(status().isUnauthorized());
        mvc.perform(get("/bff/session").session(session)).andExpect(status().isOk())
            .andExpect(jsonPath("$.authenticated").value(false));
        assertNull(session.getAttribute(HttpSessionSecurityContextRepository.SPRING_SECURITY_CONTEXT_KEY));
        var request = new MockHttpServletRequest();
        request.setSession(session);
        assertNull(clients.loadAuthorizedClient("ecommerce", authentication, request));
    }

    @Test
    void unavailableTokenEndpointAllowsTheSessionToRetry() throws Exception {
        var session = authenticatedSession();
        var authentication = authentication(session);
        var client = saveClient(session, authentication, Instant.now().plusSeconds(120));
        when(manager.authorize(any()))
            .thenThrow(new OAuth2AuthorizationException(new OAuth2Error("temporarily_unavailable")))
            .thenReturn(client);
        mvc.perform(get("/bff/session").session(session)).andExpect(status().isBadGateway());
        assertNotNull(session.getAttribute(HttpSessionSecurityContextRepository.SPRING_SECURITY_CONTEXT_KEY));
        mvc.perform(get("/bff/session").session(session)).andExpect(status().isOk())
            .andExpect(jsonPath("$.authenticated").value(true));
    }

    @Test
    void expiredAccessTokenWithoutUsableRenewalIsUnauthenticated() throws Exception {
        var session = authenticatedSession();
        var authentication = authentication(session);
        var expired = saveClient(session, authentication, Instant.now().minusSeconds(1));
        when(manager.authorize(any())).thenReturn(expired);
        mvc.perform(get("/bff/session").session(session)).andExpect(status().isOk())
            .andExpect(jsonPath("$.authenticated").value(false));
        assertNull(session.getAttribute(HttpSessionSecurityContextRepository.SPRING_SECURITY_CONTEXT_KEY));
    }

    private MockHttpSession authenticatedSession() {
        var user = mock(OidcUser.class);
        when(user.getName()).thenReturn("buyer");
        when(user.getSubject()).thenReturn("buyer");
        when(providerSession.active(any(), eq(user))).thenReturn(true);
        var session = new MockHttpSession();
        session.setAttribute(HttpSessionSecurityContextRepository.SPRING_SECURITY_CONTEXT_KEY,
            new SecurityContextImpl(new OAuth2AuthenticationToken(user, List.of(), "ecommerce")));
        session.setAttribute(TokenRevocation.KRATOS_SESSION, "fixture");
        session.setAttribute(TokenRevocation.KRATOS_SUBJECT, "buyer");
        return session;
    }

    private OAuth2AuthenticationToken authentication(MockHttpSession session) {
        return (OAuth2AuthenticationToken) ((SecurityContextImpl) session.getAttribute(
            HttpSessionSecurityContextRepository.SPRING_SECURITY_CONTEXT_KEY)).getAuthentication();
    }

    private OAuth2AuthorizedClient saveClient(MockHttpSession session, OAuth2AuthenticationToken authentication, Instant expiry) {
        var request = new MockHttpServletRequest();
        request.setSession(session);
        var client = new OAuth2AuthorizedClient(registrations.findByRegistrationId("ecommerce"), authentication.getName(),
            new OAuth2AccessToken(OAuth2AccessToken.TokenType.BEARER, "access", Instant.now().minusSeconds(300), expiry),
            new OAuth2RefreshToken("refresh", Instant.now().minusSeconds(300)));
        clients.saveAuthorizedClient(client, authentication, request, new MockHttpServletResponse());
        return client;
    }
}
