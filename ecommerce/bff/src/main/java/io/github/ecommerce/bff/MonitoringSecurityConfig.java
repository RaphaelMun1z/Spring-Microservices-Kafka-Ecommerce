package io.github.ecommerce.bff;

import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.core.annotation.Order;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.config.annotation.web.configurers.AbstractHttpConfigurer;
import org.springframework.security.config.http.SessionCreationPolicy;
import org.springframework.security.oauth2.core.OAuth2Error;
import org.springframework.security.oauth2.core.OAuth2TokenValidatorResult;
import org.springframework.security.oauth2.jwt.JwtDecoder;
import org.springframework.security.oauth2.jwt.JwtIssuerValidator;
import org.springframework.security.oauth2.jwt.JwtTypeValidator;
import org.springframework.security.oauth2.jwt.JwtValidators;
import org.springframework.security.oauth2.jwt.NimbusJwtDecoder;
import org.springframework.security.web.SecurityFilterChain;
import org.springframework.security.web.savedrequest.NullRequestCache;

@Configuration
class MonitoringSecurityConfig {
    @Bean
    JwtDecoder monitoringJwtDecoder(BffProperties config) {
        var decoder = NimbusJwtDecoder.withJwkSetUri(config.hydraPublicUrl() + "/.well-known/jwks.json")
            .validateType(false).build();
        var type = new JwtTypeValidator("JWT", "at+jwt");
        type.setAllowEmpty(true);
        decoder.setJwtValidator(JwtValidators.createDefaultWithValidators(new JwtIssuerValidator(config.issuer()), type,
            jwt -> jwt.getExpiresAt() != null && jwt.getSubject() != null && !jwt.getSubject().isBlank() &&
                jwt.getClaimAsString("client_id") != null && jwt.getAudience() != null &&
                jwt.getAudience().contains(config.audience())
                ? OAuth2TokenValidatorResult.success()
                : OAuth2TokenValidatorResult.failure(new OAuth2Error("invalid_token"))));
        return decoder;
    }

    @Bean
    @Order(1)
    SecurityFilterChain monitoring(HttpSecurity http, JwtDecoder monitoringJwtDecoder) throws Exception {
        return http.securityMatcher("/actuator/prometheus")
            .csrf(AbstractHttpConfigurer::disable)
            .sessionManagement(session -> session.sessionCreationPolicy(SessionCreationPolicy.STATELESS))
            .requestCache(cache -> cache.requestCache(new NullRequestCache()))
            .authorizeHttpRequests(auth -> auth.anyRequest().hasAuthority("SCOPE_ops.read"))
            .oauth2ResourceServer(oauth -> oauth.jwt(jwt -> jwt.decoder(monitoringJwtDecoder)))
            .build();
    }
}
