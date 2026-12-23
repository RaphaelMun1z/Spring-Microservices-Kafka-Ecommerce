package io.github.ecommerce.bff;

import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.MediaType;
import org.springframework.security.core.Authentication;
import org.springframework.security.oauth2.client.OAuth2AuthorizedClient;
import org.springframework.security.oauth2.client.web.OAuth2AuthorizedClientRepository;
import org.springframework.security.oauth2.core.oidc.user.OidcUser;
import org.springframework.security.web.authentication.logout.LogoutHandler;
import org.springframework.stereotype.Component;
import org.springframework.util.LinkedMultiValueMap;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientException;
import org.springframework.web.util.WebUtils;

@Component
class TokenRevocation implements LogoutHandler {
    static final String KRATOS_SESSION = "ecommerce.kratos.session";
    static final String KRATOS_SUBJECT = "ecommerce.kratos.subject";
    static final String LOGOUT_INCOMPLETE = "ecommerce.logout.incomplete";
    static final String LOGOUT_IN_PROGRESS = "ecommerce.logout.in.progress";
    private static final Logger logger = LoggerFactory.getLogger(TokenRevocation.class);
    private final BffProperties config;
    private final RestClient http;
    private final OAuth2AuthorizedClientRepository clients;

    TokenRevocation(BffProperties config, RestClient http, OAuth2AuthorizedClientRepository clients) {
        this.config = config;
        this.http = http;
        this.clients = clients;
    }

    @Override
    public void logout(HttpServletRequest request, HttpServletResponse response, Authentication authentication) {
        if (authentication == null) return;
        var session = request.getSession(false);
        if (session == null) return;
        synchronized (WebUtils.getSessionMutex(session)) {
            session.setAttribute(LOGOUT_IN_PROGRESS, true);
            revokeSession(request, response, authentication);
        }
    }

    private void revokeSession(HttpServletRequest request, HttpServletResponse response, Authentication authentication) {
        revokeAuthorizedClient(request, response, authentication);
        if (authentication.getPrincipal() instanceof OidcUser user) {
            var session = request.getSession(false);
            String sid = user.getClaimAsString("sid");
            if (sid != null && !sid.isBlank()) {
                deactivate(request, config.hydraAdminUrl() + "/admin/oauth2/auth/sessions/login?sid={id}", sid);
            } else {
                request.setAttribute(LOGOUT_INCOMPLETE, true);
            }
            if (session != null && user.getSubject().equals(session.getAttribute(KRATOS_SUBJECT)) &&
                session.getAttribute(KRATOS_SESSION) instanceof String id && !id.isBlank()) {
                deactivate(request, config.kratosAdminUrl() + "/admin/sessions/{id}", id);
            } else {
                request.setAttribute(LOGOUT_INCOMPLETE, true);
            }
        }
    }

    void revokeAuthorizedClient(HttpServletRequest request, HttpServletResponse response, Authentication authentication) {
        OAuth2AuthorizedClient client = clients.loadAuthorizedClient("ecommerce", authentication, request);
        if (client != null) {
            if (client.getRefreshToken() != null) {
                revoke(request, client.getRefreshToken().getTokenValue(), "refresh_token");
            }
            revoke(request, client.getAccessToken().getTokenValue(), "access_token");
            clients.removeAuthorizedClient("ecommerce", authentication, request, response);
        }
    }

    private void deactivate(HttpServletRequest request, String url, String id) {
        try {
            http.delete().uri(url, id).retrieve().toBodilessEntity();
        } catch (RestClientException ex) {
            request.setAttribute(LOGOUT_INCOMPLETE, true);
            logger.warn("Não foi possível encerrar sessão no provedor de identidade");
        }
    }

    private void revoke(HttpServletRequest request, String token, String type) {
        var form = new LinkedMultiValueMap<String, String>();
        form.add("token", token);
        form.add("token_type_hint", type);
        try {
            http.post().uri(config.hydraPublicUrl() + "/oauth2/revoke")
                .headers(headers -> headers.setBasicAuth(config.clientId(), config.clientSecret()))
                .contentType(MediaType.APPLICATION_FORM_URLENCODED).body(form)
                .retrieve().toBodilessEntity();
        } catch (RestClientException ex) {
            request.setAttribute(LOGOUT_INCOMPLETE, true);
            // A sessão local ainda precisa ser encerrada quando o provedor está indisponível.
            logger.warn("Não foi possível revogar {} no Hydra durante logout", type);
        }
    }
}
