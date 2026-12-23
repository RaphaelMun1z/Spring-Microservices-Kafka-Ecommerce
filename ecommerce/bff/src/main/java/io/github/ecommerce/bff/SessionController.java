package io.github.ecommerce.bff;

import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.security.core.Authentication;
import org.springframework.security.oauth2.core.oidc.user.OidcUser;
import org.springframework.security.web.csrf.CsrfToken;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
class SessionController {
    record Session(boolean authenticated, String subject, String csrfHeader, String csrfToken) {}
    private final OAuthSession oauthSession;

    SessionController(OAuthSession oauthSession) {
        this.oauthSession = oauthSession;
    }

    @GetMapping("/bff/session")
    Session session(Authentication authentication, CsrfToken csrf, HttpServletRequest request, HttpServletResponse response) {
        boolean active = oauthSession.accessToken(request, response, authentication) != null;
        return new Session(active, active ? ((OidcUser) authentication.getPrincipal()).getSubject() : null,
            csrf.getHeaderName(), csrf.getToken());
    }
}
