package io.github.ecommerce.bff;

import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import java.time.Instant;
import java.util.Set;
import org.springframework.http.HttpStatus;
import org.springframework.security.core.Authentication;
import org.springframework.security.oauth2.client.OAuth2AuthorizeRequest;
import org.springframework.security.oauth2.client.OAuth2AuthorizedClient;
import org.springframework.security.oauth2.client.OAuth2AuthorizedClientManager;
import org.springframework.security.oauth2.client.authentication.OAuth2AuthenticationToken;
import org.springframework.security.oauth2.client.web.OAuth2AuthorizedClientRepository;
import org.springframework.security.oauth2.core.OAuth2AuthorizationException;
import org.springframework.security.oauth2.core.oidc.user.OidcUser;
import org.springframework.security.web.authentication.logout.SecurityContextLogoutHandler;
import org.springframework.stereotype.Component;
import org.springframework.web.client.RestClientException;
import org.springframework.web.server.ResponseStatusException;
import org.springframework.web.util.WebUtils;

@Component
class OAuthSession {
    private static final Set<String> TERMINAL_ERRORS = Set.of("invalid_grant", "invalid_client",
        "invalid_token", "unauthorized_client", "invalid_scope", "unsupported_grant_type", "invalid_request");
    private final ProviderSession providerSession;
    private final OAuth2AuthorizedClientRepository clients;
    private final OAuth2AuthorizedClientManager manager;
    private final SecurityContextLogoutHandler clear = new SecurityContextLogoutHandler();

    OAuthSession(ProviderSession providerSession, OAuth2AuthorizedClientRepository clients,
                 OAuth2AuthorizedClientManager manager) {
        this.providerSession = providerSession;
        this.clients = clients;
        this.manager = manager;
        // Keep an anonymous session so the CSRF token returned by /bff/session is usable.
        clear.setInvalidateHttpSession(false);
    }

    String accessToken(HttpServletRequest request, HttpServletResponse response, Authentication authentication) {
        var session = request.getSession(false);
        if (session == null || !(authentication instanceof OAuth2AuthenticationToken oauth) ||
            !oauth.isAuthenticated() || !"ecommerce".equals(oauth.getAuthorizedClientRegistrationId()) ||
            !(oauth.getPrincipal() instanceof OidcUser user)) {
            return null;
        }
        try {
            synchronized (WebUtils.getSessionMutex(session)) {
                if (Boolean.TRUE.equals(session.getAttribute(TokenRevocation.LOGOUT_IN_PROGRESS))) return null;
                OAuth2AuthorizedClient client = clients.loadAuthorizedClient("ecommerce", authentication, request);
                if (client == null || !authentication.getName().equals(client.getPrincipalName())) {
                    clearAuthorization(request, response, authentication);
                    return null;
                }
                if (!providerSession.active(request, user)) return null;

                try {
                    client = manager.authorize(OAuth2AuthorizeRequest.withAuthorizedClient(client)
                        .principal(authentication).attribute(HttpServletRequest.class.getName(), request)
                        .attribute(HttpServletResponse.class.getName(), response).build());
                } catch (OAuth2AuthorizationException ex) {
                    if (!TERMINAL_ERRORS.contains(ex.getError().getErrorCode())) {
                        throw new ResponseStatusException(HttpStatus.BAD_GATEWAY, "Provedor OAuth temporariamente indisponível.");
                    }
                    clearAuthorization(request, response, authentication);
                    return null;
                }
                if (client == null || client.getAccessToken().getExpiresAt() == null ||
                    !client.getAccessToken().getExpiresAt().isAfter(Instant.now())) {
                    clearAuthorization(request, response, authentication);
                    return null;
                }
                return client.getAccessToken().getTokenValue();
            }
        } catch (IllegalStateException ex) {
            return null;
        } catch (RestClientException ex) {
            throw new ResponseStatusException(HttpStatus.BAD_GATEWAY, "Provedor OAuth temporariamente indisponível.");
        }
    }

    private void clearAuthorization(HttpServletRequest request, HttpServletResponse response, Authentication authentication) {
        clients.removeAuthorizedClient("ecommerce", authentication, request, response);
        var session = request.getSession(false);
        if (session != null) {
            session.removeAttribute(TokenRevocation.KRATOS_SESSION);
            session.removeAttribute(TokenRevocation.KRATOS_SUBJECT);
            session.removeAttribute(ProviderSession.PENDING_CONSENT);
        }
        clear.logout(request, response, authentication);
    }
}
