package io.github.ecommerce.bff;

import jakarta.servlet.http.Cookie;
import java.time.Instant;
import java.util.List;
import java.util.Set;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpMethod;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.mock.web.MockHttpSession;
import org.springframework.security.oauth2.client.OAuth2AuthorizedClient;
import org.springframework.security.oauth2.client.RefreshTokenOAuth2AuthorizedClientProvider;
import org.springframework.security.oauth2.client.authentication.OAuth2AuthenticationToken;
import org.springframework.security.oauth2.client.web.DefaultOAuth2AuthorizedClientManager;
import org.springframework.security.oauth2.client.web.HttpSessionOAuth2AuthorizedClientRepository;
import org.springframework.security.oauth2.core.OAuth2AccessToken;
import org.springframework.security.oauth2.core.OAuth2RefreshToken;
import org.springframework.security.oauth2.core.endpoint.OAuth2AccessTokenResponse;
import org.springframework.security.oauth2.core.oidc.user.OidcUser;
import org.springframework.test.web.client.MockRestServiceServer;
import org.springframework.web.client.RestClient;
import org.springframework.web.server.ResponseStatusException;
import static org.hamcrest.Matchers.containsString;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.*;
import static org.springframework.test.web.client.response.MockRestResponseCreators.*;

/** Provider responses and tokens are fixtures. No real Ory instance is started by these tests. */
class BffSessionLifecycleTests {
    private final BffProperties config = new BffProperties("http://bff", "http://shop",
        "http://hydra/", "http://hydra", "http://hydra-admin", "http://kratos",
        "http://kratos-admin", "http://gateway", "https://api.example.invalid", "ecommerce-bff", "fixture",
        Set.of("mobile-shop"));
    private final OidcUser user = mock(OidcUser.class);
    private final MockHttpServletRequest request = new MockHttpServletRequest();
    private final MockHttpServletResponse response = new MockHttpServletResponse();
    private final MockHttpSession session = new MockHttpSession();
    private final RestClient.Builder builder = RestClient.builder();
    private final MockRestServiceServer server = MockRestServiceServer.bindTo(builder).build();
    private final RestClient http = builder.build();

    BffSessionLifecycleTests() {
        when(user.getSubject()).thenReturn("buyer");
        when(user.getName()).thenReturn("buyer");
        when(user.getClaimAsString("sid")).thenReturn("hydra-session");
        request.setSession(session);
        request.setCookies(new Cookie("ory_kratos_session", "fixture"));
    }

    @Test
    void checksExactBoundSessionSubjectAndExpiry() {
        bind();
        var provider = new ProviderSession(config, http);
        expectSession("kratos-session", "buyer", Instant.now().plusSeconds(300).toString());
        assertTrue(provider.active(request, user));
        server.verify();

        server.reset();
        expectSession("different-session", "buyer", Instant.now().plusSeconds(300).toString());
        assertFalse(provider.active(request, user));
        server.verify();

        server.reset();
        expectSession("kratos-session", "other-buyer", Instant.now().plusSeconds(300).toString());
        assertFalse(provider.active(request, user));
        server.verify();

        server.reset();
        expectSession("kratos-session", "buyer", Instant.now().minusSeconds(1).toString());
        assertFalse(provider.active(request, user));
        server.verify();

        server.reset();
        expectSession("kratos-session", "buyer", "malformed");
        assertStatus(HttpStatus.BAD_GATEWAY, () -> provider.active(request, user));
        server.verify();

        server.reset();
        server.expect(requestTo("http://kratos/sessions/whoami"))
            .andRespond(withStatus(HttpStatus.UNAUTHORIZED));
        assertFalse(provider.active(request, user));
        server.verify();

        server.reset();
        server.expect(requestTo("http://kratos/sessions/whoami"))
            .andRespond(withStatus(HttpStatus.FORBIDDEN));
        assertFalse(provider.active(request, user));
        server.verify();

        server.reset();
        server.expect(requestTo("http://kratos/sessions/whoami"))
            .andRespond(withSuccess(identitySession("kratos-session").replace("\"verified\":true", "\"verified\":false"), MediaType.APPLICATION_JSON));
        assertFalse(provider.active(request, user));
        server.verify();

        server.reset();
        request.setCookies();
        assertFalse(provider.active(request, user));
        server.verify();

        request.setCookies(new Cookie("ory_kratos_session", "fixture"));
        session.setAttribute(TokenRevocation.LOGOUT_IN_PROGRESS, true);
        assertFalse(provider.active(request, user));
        server.verify();
    }

    @Test
    void refusesConsentIfAssuranceOrScopeIsInsufficient() {
        var consent = new ConsentController(config, http, new ProviderSession(config, http));
        server.expect(requestTo("http://kratos/sessions/whoami"))
            .andRespond(withStatus(HttpStatus.FORBIDDEN));
        assertStatus(HttpStatus.UNAUTHORIZED, () -> consent.consent("challenge", request));
        server.verify();

        server.reset();
        server.expect(requestTo("http://kratos/sessions/whoami"))
            .andRespond(withSuccess(identitySession("kratos-session"), MediaType.APPLICATION_JSON));
        expectConsent("catalog.manage");
        assertStatus(HttpStatus.FORBIDDEN, () -> consent.consent("challenge", request));
        server.verify();
    }

    @Test
    void acceptsConsentOnlyForTheSameVerifiedKratosSession() {
        var provider = new ProviderSession(config, http);
        var consent = new ConsentController(config, http, provider);
        expectConsentDecision("another-session");
        assertStatus(HttpStatus.FORBIDDEN,
            () -> consent.decide(new ConsentController.Decision("challenge", true), request));
        assertNull(session.getAttribute(ProviderSession.PENDING_CONSENT));
        server.verify();

        server.reset();
        session.setAttribute(TokenRevocation.KRATOS_SESSION, "previous-session");
        session.setAttribute(TokenRevocation.KRATOS_SUBJECT, "buyer");
        expectConsentDecision("kratos-session");
        assertEquals("http://hydra/oauth2/auth?consent_verifier=fixture",
            consent.decide(new ConsentController.Decision("challenge", true), request).redirectUrl());
        assertEquals("previous-session", session.getAttribute(TokenRevocation.KRATOS_SESSION));
        assertEquals("buyer", session.getAttribute(TokenRevocation.KRATOS_SUBJECT));
        assertEquals(new ProviderSession.Binding("kratos-session", "buyer"),
            session.getAttribute(ProviderSession.PENDING_CONSENT));
        server.verify();

        server.reset();
        expectSession("kratos-session", "buyer", Instant.now().plusSeconds(300).toString());
        assertTrue(provider.completeLogin(request, user));
        assertEquals("kratos-session", session.getAttribute(TokenRevocation.KRATOS_SESSION));
        assertNull(session.getAttribute(ProviderSession.PENDING_CONSENT));
        assertFalse(provider.completeLogin(request, user));
        server.verify();
    }

    @Test
    void additionalBuyerClientCanConsentWithoutCreatingOrReplacingBffBinding() {
        var provider = new ProviderSession(config, http);
        var consent = new ConsentController(config, http, provider);
        bind();
        server.expect(requestTo("http://kratos/sessions/whoami"))
            .andRespond(withSuccess(identitySession("kratos-session"), MediaType.APPLICATION_JSON));
        expectConsent("mobile-shop", "orders.read", "https://api.example.invalid");
        assertEquals("mobile-shop", consent.consent("challenge", request).clientId());
        server.verify();

        server.reset();
        expectConsentDecision("mobile-shop", "kratos-session");
        assertEquals("http://hydra/oauth2/auth?consent_verifier=fixture",
            consent.decide(new ConsentController.Decision("challenge", true), request).redirectUrl());
        assertNull(session.getAttribute(ProviderSession.PENDING_CONSENT));
        assertEquals("kratos-session", session.getAttribute(TokenRevocation.KRATOS_SESSION));
        assertFalse(provider.completeLogin(request, user));
        server.verify();
    }

    @Test
    void rejectsUnlistedClientsAndDisallowedAudienceOrScopes() {
        var consent = new ConsentController(config, http, new ProviderSession(config, http));
        for (List<String> rejected : List.of(
            List.of("unknown", "orders.read", "https://api.example.invalid"),
            List.of("mobile-shop", "catalog.manage", "https://api.example.invalid"),
            List.of("mobile-shop", "orders.read", "https://other.example.invalid"))) {
            server.reset();
            server.expect(requestTo("http://kratos/sessions/whoami"))
                .andRespond(withSuccess(identitySession("kratos-session"), MediaType.APPLICATION_JSON));
            expectConsent(rejected.get(0), rejected.get(1), rejected.get(2));
            assertStatus(HttpStatus.FORBIDDEN, () -> consent.consent("challenge", request));
            assertNull(session.getAttribute(ProviderSession.PENDING_CONSENT));
            server.verify();
        }
    }

    @Test
    void callbackRejectsChangedOrInsufficientBrowserSessionWithoutReplacingBinding() {
        var provider = new ProviderSession(config, http);
        bind();
        provider.stageConsent(request, new ProviderSession.Binding("new-session", "buyer"));
        expectSession("different-session", "buyer", Instant.now().plusSeconds(300).toString());
        assertFalse(provider.completeLogin(request, user));
        assertNull(session.getAttribute(ProviderSession.PENDING_CONSENT));
        assertEquals("kratos-session", session.getAttribute(TokenRevocation.KRATOS_SESSION));
        server.verify();

        server.reset();
        provider.stageConsent(request, new ProviderSession.Binding("new-session", "buyer"));
        server.expect(requestTo("http://kratos/sessions/whoami")).andRespond(withStatus(HttpStatus.FORBIDDEN));
        assertFalse(provider.completeLogin(request, user));
        assertEquals("kratos-session", session.getAttribute(TokenRevocation.KRATOS_SESSION));
        assertNull(session.getAttribute(ProviderSession.PENDING_CONSENT));
        server.verify();
    }

    @Test
    void callbackCannotReportLoginSuccessWithoutLiveProviderBinding() throws Exception {
        var provider = mock(ProviderSession.class);
        var revocation = mock(TokenRevocation.class);
        var handler = new SecurityConfig().loginSuccessHandler(config, provider, revocation);
        handler.onAuthenticationSuccess(request, response, authentication());
        assertEquals(401, response.getStatus());
        assertTrue(session.isInvalid());
        verify(revocation).revokeAuthorizedClient(eq(request), eq(response), any());

        var validRequest = new MockHttpServletRequest();
        var validSession = new MockHttpSession();
        validRequest.setSession(validSession);
        var validResponse = new MockHttpServletResponse();
        when(provider.completeLogin(validRequest, user)).thenReturn(true);
        handler.onAuthenticationSuccess(validRequest, validResponse, authentication());
        assertEquals("http://shop/", validResponse.getRedirectedUrl());
        assertFalse(validSession.isInvalid());
    }

    @Test
    void springManagerRenewsExpiredTokenBeforeForwardingCheckout() {
        bind();
        var registrations = new SecurityConfig().registrations(config);
        var repository = new HttpSessionOAuth2AuthorizedClientRepository();
        var authentication = authentication();
        var expired = new OAuth2AuthorizedClient(registrations.findByRegistrationId("ecommerce"),
            "buyer", new OAuth2AccessToken(OAuth2AccessToken.TokenType.BEARER, "expired",
                Instant.now().minusSeconds(600), Instant.now().minusSeconds(1), Set.of("orders.write")),
            new OAuth2RefreshToken("old-refresh", Instant.now().minusSeconds(600)));
        repository.saveAuthorizedClient(expired, authentication, request, response);
        var refresh = new RefreshTokenOAuth2AuthorizedClientProvider();
        refresh.setAccessTokenResponseClient(grant -> {
            assertEquals("old-refresh", grant.getRefreshToken().getTokenValue());
            return OAuth2AccessTokenResponse.withToken("renewed").tokenType(OAuth2AccessToken.TokenType.BEARER)
                .expiresIn(300).refreshToken("rotated-refresh").scopes(Set.of("orders.write")).build();
        });
        var manager = new DefaultOAuth2AuthorizedClientManager(registrations, repository);
        manager.setAuthorizedClientProvider(refresh);
        var oauth = new OAuthSession(new ProviderSession(config, http), repository, manager);
        var api = new ApiController(config, http, oauth);
        request.setMethod("POST");
        request.setRequestURI("/api/orders");
        request.addHeader("Idempotency-Key", "fixture-key");
        expectSession("kratos-session", "buyer", Instant.now().plusSeconds(300).toString());
        server.expect(requestTo("http://gateway/internal/bff/api/orders")).andExpect(method(HttpMethod.POST))
            .andExpect(header("Authorization", "Bearer renewed"))
            .andExpect(header("Idempotency-Key", "fixture-key"))
            .andRespond(withStatus(HttpStatus.CREATED).header("X-Ecommerce-Protected-Gateway", "true")
                .contentType(MediaType.APPLICATION_JSON).body("{}"));
        assertEquals(HttpStatus.CREATED, api.changeOrder(request, response, authentication, new byte[]{'{','}'}).getStatusCode());
        OAuth2AuthorizedClient renewed = repository.loadAuthorizedClient("ecommerce", authentication, request);
        assertEquals("rotated-refresh", renewed.getRefreshToken().getTokenValue());
        server.verify();
    }

    @Test
    void privateForwardRequiresTheProtectedGatewayResponse() {
        var oauth = mock(OAuthSession.class);
        when(oauth.accessToken(eq(request), eq(response), any())).thenReturn("access");
        var api = new ApiController(config, http, oauth);
        request.setMethod("POST");
        request.setRequestURI("/api/orders");
        server.expect(requestTo("http://gateway/internal/bff/api/orders"))
            .andExpect(method(HttpMethod.POST)).andExpect(header("Authorization", "Bearer access"))
            .andRespond(withStatus(HttpStatus.NOT_FOUND));
        assertStatus(HttpStatus.SERVICE_UNAVAILABLE,
            () -> api.changeOrder(request, response, authentication(), new byte[]{'{','}'}));
        server.verify();
    }

    @Test
    void logoutAttemptsAllRevocationsAndReportsPartialFailure() {
        bind();
        var registration = new SecurityConfig().registrations(config).findByRegistrationId("ecommerce");
        var repository = new HttpSessionOAuth2AuthorizedClientRepository();
        var authentication = authentication();
        repository.saveAuthorizedClient(new OAuth2AuthorizedClient(registration, "buyer",
            new OAuth2AccessToken(OAuth2AccessToken.TokenType.BEARER, "access",
                Instant.now(), Instant.now().plusSeconds(300)),
            new OAuth2RefreshToken("refresh", Instant.now())), authentication, request, response);
        server.expect(requestTo("http://hydra/oauth2/revoke")).andExpect(method(HttpMethod.POST))
            .andExpect(content().string(containsString("token_type_hint=refresh_token")))
            .andRespond(withStatus(HttpStatus.BAD_GATEWAY));
        server.expect(requestTo("http://hydra/oauth2/revoke")).andExpect(method(HttpMethod.POST))
            .andExpect(content().string(containsString("token_type_hint=access_token")))
            .andRespond(withSuccess());
        server.expect(requestTo("http://hydra-admin/admin/oauth2/auth/sessions/login?sid=hydra-session"))
            .andExpect(method(HttpMethod.DELETE)).andRespond(withSuccess());
        server.expect(requestTo("http://kratos-admin/admin/sessions/kratos-session"))
            .andExpect(method(HttpMethod.DELETE)).andRespond(withSuccess());
        new TokenRevocation(config, http, repository).logout(request, response, authentication);
        assertEquals(Boolean.TRUE, request.getAttribute(TokenRevocation.LOGOUT_INCOMPLETE));
        assertEquals(Boolean.TRUE, session.getAttribute(TokenRevocation.LOGOUT_IN_PROGRESS));
        assertNull(repository.loadAuthorizedClient("ecommerce", authentication, request));
        server.verify();
    }

    private void bind() {
        session.setAttribute(TokenRevocation.KRATOS_SESSION, "kratos-session");
        session.setAttribute(TokenRevocation.KRATOS_SUBJECT, "buyer");
    }

    private OAuth2AuthenticationToken authentication() {
        return new OAuth2AuthenticationToken(user, List.of(), "ecommerce");
    }

    private void expectSession(String id, String subject, String expires) {
        server.expect(requestTo("http://kratos/sessions/whoami"))
            .andExpect(header("Cookie", "ory_kratos_session=fixture"))
            .andRespond(withSuccess("""
                {"id":"%s","active":true,"expires_at":"%s","identity":{"id":"%s","traits":{"email":"buyer@example.invalid"},
                 "verifiable_addresses":[{"value":"buyer@example.invalid","verified":true}]}}
                """.formatted(id, expires, subject), MediaType.APPLICATION_JSON));
    }

    private String identitySession(String id) {
        return """
            {"id":"%s","active":true,"expires_at":"%s","identity":{"id":"buyer","traits":{"email":"buyer@example.invalid"},
             "verifiable_addresses":[{"value":"buyer@example.invalid","verified":true}]}}
            """.formatted(id, Instant.now().plusSeconds(300));
    }

    private void expectConsent(String scope) {
        expectConsent("ecommerce-bff", scope, "https://api.example.invalid");
    }

    private void expectConsent(String clientId, String scope, String audience) {
        server.expect(requestTo("http://hydra-admin/admin/oauth2/auth/requests/consent?consent_challenge=challenge"))
            .andRespond(withSuccess("""
                {"subject":"buyer","client":{"client_id":"%s"},"requested_scope":["%s"],
                 "requested_access_token_audience":["%s"]}
                """.formatted(clientId, scope, audience), MediaType.APPLICATION_JSON));
    }

    private void expectConsentDecision(String finalSessionId) {
        expectConsentDecision("ecommerce-bff", finalSessionId);
    }

    private void expectConsentDecision(String clientId, String finalSessionId) {
        server.expect(requestTo("http://kratos/sessions/whoami"))
            .andRespond(withSuccess(identitySession("kratos-session"), MediaType.APPLICATION_JSON));
        expectConsent(clientId, "orders.read", "https://api.example.invalid");
        server.expect(requestTo("http://hydra-admin/admin/oauth2/auth/requests/consent/accept?consent_challenge=challenge"))
            .andExpect(method(HttpMethod.PUT))
            .andRespond(withSuccess("""
                {"redirect_to":"http://hydra/oauth2/auth?consent_verifier=fixture"}
                """, MediaType.APPLICATION_JSON));
        server.expect(requestTo("http://kratos/sessions/whoami"))
            .andRespond(withSuccess(identitySession(finalSessionId), MediaType.APPLICATION_JSON));
    }

    private void assertStatus(HttpStatus status, org.junit.jupiter.api.function.Executable action) {
        assertEquals(status, assertThrows(ResponseStatusException.class, action).getStatusCode());
    }
}
