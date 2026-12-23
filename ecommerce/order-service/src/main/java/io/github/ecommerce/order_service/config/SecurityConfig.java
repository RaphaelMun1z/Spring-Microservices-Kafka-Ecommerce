package io.github.ecommerce.order_service.config;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Profile;
import org.springframework.security.config.annotation.web.configuration.EnableWebSecurity;
import org.springframework.security.oauth2.core.OAuth2Error;
import org.springframework.security.oauth2.core.OAuth2TokenValidatorResult;
import org.springframework.security.oauth2.jwt.JwtValidators;
import org.springframework.http.HttpMethod;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.config.annotation.web.configurers.AbstractHttpConfigurer;
import org.springframework.security.config.http.SessionCreationPolicy;
import org.springframework.security.oauth2.jwt.NimbusJwtDecoder;
import org.springframework.security.oauth2.jwt.JwtDecoder;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.security.oauth2.core.OAuth2TokenValidator;
import org.springframework.security.oauth2.jwt.JwtIssuerValidator;
import org.springframework.security.oauth2.jwt.JwtTypeValidator;
import org.springframework.security.web.SecurityFilterChain;

@Configuration
@EnableWebSecurity
public class SecurityConfig {
    @Bean
    @Profile("local")
    SecurityFilterChain localSecurity(HttpSecurity http) throws Exception {
        return http.csrf(AbstractHttpConfigurer::disable)
            .authorizeHttpRequests(auth -> auth.anyRequest().permitAll()).build();
    }

    @Bean
    @Profile("!local")
    JwtDecoder jwtDecoder(
        @Value("${OIDC_ISSUER_URI}") String issuer,
        @Value("${OIDC_JWKS_URI}") String jwks,
        @Value("${OIDC_AUDIENCE}") String audience) {

        if (issuer.isBlank() || jwks.isBlank() || audience.isBlank()) {
            throw new IllegalArgumentException("OIDC issuer, JWKS e audience obrigatórios.");
        }
        var decoder = NimbusJwtDecoder.withJwkSetUri(jwks).validateType(false).build();
        decoder.setJwtValidator(tokenValidator(issuer, audience));
        return decoder;
    }

    static OAuth2TokenValidator<Jwt> tokenValidator(String issuer, String audience) {
        var typeValidator = new JwtTypeValidator("JWT", "at+jwt");
        typeValidator.setAllowEmpty(true);
        return JwtValidators.createDefaultWithValidators(new JwtIssuerValidator(issuer), typeValidator,
            jwt -> jwt.getExpiresAt() != null && jwt.getSubject() != null && !jwt.getSubject().isBlank() &&
                jwt.getClaimAsString("client_id") != null &&
                jwt.getAudience() != null && jwt.getAudience().contains(audience)
                ? OAuth2TokenValidatorResult.success()
                : OAuth2TokenValidatorResult.failure(new OAuth2Error("invalid_token")));
    }

    @Bean
    @Profile("!local")
    SecurityFilterChain security(HttpSecurity http, JwtDecoder decoder) throws Exception {
        return http.csrf(AbstractHttpConfigurer::disable)
            .sessionManagement(session -> session.sessionCreationPolicy(SessionCreationPolicy.STATELESS))
            .authorizeHttpRequests(auth -> auth
                .requestMatchers("/actuator/health", "/actuator/health/liveness", "/actuator/health/readiness").permitAll()
                .requestMatchers("/api/orders/instance", "/actuator/**", "/v3/api-docs/**")
                    .hasAuthority("SCOPE_ops.read")
                .requestMatchers("/api/orders/admin/discounts/**").hasAuthority("SCOPE_catalog.manage")
                .requestMatchers("/api/orders/admin/revenue/**").hasAuthority("SCOPE_payment.manage")
                .requestMatchers(HttpMethod.POST, "/api/orders/*/publish").hasAuthority("SCOPE_orders.admin")
                .requestMatchers(HttpMethod.POST, "/api/orders/*/refund").hasAuthority("SCOPE_orders.admin")
                .requestMatchers(HttpMethod.POST, "/api/orders", "/api/orders/quote", "/api/orders/*/cancel").hasAuthority("SCOPE_orders.write")
                .requestMatchers(HttpMethod.GET, "/api/orders", "/api/orders/*").hasAuthority("SCOPE_orders.read")
                .anyRequest().denyAll())
            .oauth2ResourceServer(oauth -> oauth.jwt(jwt -> jwt.decoder(decoder)))
            .build();
    }
}
