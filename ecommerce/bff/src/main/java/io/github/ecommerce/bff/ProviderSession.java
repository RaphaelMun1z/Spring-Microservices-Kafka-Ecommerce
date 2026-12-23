package io.github.ecommerce.bff;

import jakarta.servlet.http.Cookie;
import jakarta.servlet.http.HttpServletRequest;
import java.time.Instant;
import java.time.format.DateTimeParseException;
import java.util.Arrays;
import org.springframework.http.HttpStatus;
import org.springframework.security.oauth2.core.oidc.user.OidcUser;
import org.springframework.stereotype.Component;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientException;
import org.springframework.web.client.RestClientResponseException;
import org.springframework.web.server.ResponseStatusException;
import org.springframework.web.util.WebUtils;
import tools.jackson.databind.JsonNode;

@Component
class ProviderSession {
    static final String PENDING_CONSENT = "ecommerce.kratos.pending-consent";
    record Binding(String id, String subject) {}

    private final BffProperties config;
    private final RestClient http;

    ProviderSession(BffProperties config, RestClient http) {
        this.config = config;
        this.http = http;
    }

    boolean active(HttpServletRequest request, OidcUser user) {
        var session = request.getSession(false);
        if (user == null || session == null) {
            return false;
        }
        try {
            synchronized (WebUtils.getSessionMutex(session)) {
                if (!user.getSubject().equals(session.getAttribute(TokenRevocation.KRATOS_SUBJECT)) ||
                    Boolean.TRUE.equals(session.getAttribute(TokenRevocation.LOGOUT_IN_PROGRESS)) ||
                    !(session.getAttribute(TokenRevocation.KRATOS_SESSION) instanceof String id) || id.isBlank()) {
                    return false;
                }
                return matchesCurrent(request, new Binding(id, user.getSubject()));
            }
        } catch (IllegalStateException ex) {
            return false;
        }
    }

    boolean completeLogin(HttpServletRequest request, OidcUser user) {
        var session = request.getSession(false);
        if (session == null) return false;
        try {
            synchronized (WebUtils.getSessionMutex(session)) {
                var pending = session.getAttribute(PENDING_CONSENT);
                session.removeAttribute(PENDING_CONSENT);
                if (Boolean.TRUE.equals(session.getAttribute(TokenRevocation.LOGOUT_IN_PROGRESS)) ||
                    !(pending instanceof Binding binding) || !binding.subject().equals(user.getSubject()) ||
                    !matchesCurrent(request, binding)) {
                    return false;
                }
                session.setAttribute(TokenRevocation.KRATOS_SESSION, binding.id());
                session.setAttribute(TokenRevocation.KRATOS_SUBJECT, binding.subject());
                return true;
            }
        } catch (IllegalStateException ex) {
            return false;
        }
    }

    void stageConsent(HttpServletRequest request, Binding binding) {
        var session = request.getSession(false);
        if (session == null) throw new ResponseStatusException(HttpStatus.UNAUTHORIZED);
        try {
            synchronized (WebUtils.getSessionMutex(session)) {
                if (Boolean.TRUE.equals(session.getAttribute(TokenRevocation.LOGOUT_IN_PROGRESS))) {
                    throw new ResponseStatusException(HttpStatus.UNAUTHORIZED);
                }
                session.setAttribute(PENDING_CONSENT, binding);
            }
        } catch (IllegalStateException ex) {
            throw new ResponseStatusException(HttpStatus.UNAUTHORIZED);
        }
    }

    private boolean matchesCurrent(HttpServletRequest request, Binding binding) {
        try {
            return binding.equals(current(request));
        } catch (ResponseStatusException ex) {
            if (ex.getStatusCode() == HttpStatus.UNAUTHORIZED || ex.getStatusCode() == HttpStatus.FORBIDDEN) return false;
            throw ex;
        }
    }

    Binding current(HttpServletRequest request) {
        Cookie[] cookies = request.getCookies();
        String cookie = cookies == null ? null : Arrays.stream(cookies)
            .filter(value -> "ory_kratos_session".equals(value.getName()))
            .map(value -> value.getName() + "=" + value.getValue()).findFirst().orElse(null);
        if (cookie == null) throw new ResponseStatusException(HttpStatus.UNAUTHORIZED);
        try {
            // The public endpoint applies Kratos' highest_available assurance policy.
            JsonNode session = http.get().uri(config.kratosPublicUrl() + "/sessions/whoami")
                .header("Cookie", cookie).retrieve().body(JsonNode.class);
            if (session == null || !session.path("active").asBoolean() ||
                !Instant.parse(session.path("expires_at").asString("")).isAfter(Instant.now())) {
                throw new ResponseStatusException(HttpStatus.UNAUTHORIZED);
            }
            String id = session.path("id").asString("");
            if (id.isBlank()) throw new ResponseStatusException(HttpStatus.BAD_GATEWAY, "Resposta Kratos inválida");
            return new Binding(id, verifiedSubject(session));
        } catch (RestClientResponseException ex) {
            throw new ResponseStatusException(ex.getStatusCode().is4xxClientError() ?
                HttpStatus.UNAUTHORIZED : HttpStatus.BAD_GATEWAY);
        } catch (RestClientException ex) {
            throw new ResponseStatusException(HttpStatus.BAD_GATEWAY);
        } catch (DateTimeParseException ex) {
            throw new ResponseStatusException(HttpStatus.BAD_GATEWAY, "Resposta Kratos inválida");
        }
    }

    private String verifiedSubject(JsonNode session) {
        JsonNode identity = session.path("identity");
        String email = identity.path("traits").path("email").asString("");
        boolean verified = false;
        for (JsonNode address : identity.path("verifiable_addresses")) {
            if (!email.isBlank() && email.equals(address.path("value").asString()) && address.path("verified").asBoolean()) {
                verified = true;
            }
        }
        String subject = identity.path("id").asString("");
        if (!verified || subject.isBlank()) {
            throw new ResponseStatusException(HttpStatus.FORBIDDEN, "Identidade verificada obrigatória");
        }
        return subject;
    }
}
