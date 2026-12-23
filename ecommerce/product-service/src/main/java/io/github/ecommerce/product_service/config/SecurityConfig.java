package io.github.ecommerce.product_service.config;

import jakarta.servlet.DispatcherType;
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
                .dispatcherTypeMatchers(DispatcherType.ERROR).permitAll()
                .requestMatchers("/actuator/health", "/actuator/health/liveness", "/actuator/health/readiness").permitAll()
                .requestMatchers("/actuator/**", "/v3/api-docs/**")
                    .hasAuthority("SCOPE_ops.read")
                .requestMatchers("/api/products/admin/**", "/api/product-families/admin/**").hasAuthority("SCOPE_catalog.manage")
                .requestMatchers(HttpMethod.POST, "/api/products/*/deactivate").hasAuthority("SCOPE_catalog.manage")
                .requestMatchers(HttpMethod.PUT, "/api/products/*", "/api/products/*/category", "/api/products/*/categories",
                    "/api/categories/*", "/api/categories/*/parent", "/api/product-families/*").hasAuthority("SCOPE_catalog.manage")
                .requestMatchers(HttpMethod.GET, "/api/products", "/api/products/*", "/api/categories",
                    "/api/product-families", "/api/product-families/*", "/api/product-families/*/variants").permitAll()
                .requestMatchers(HttpMethod.POST, "/internal/catalog/quote").permitAll()
                .anyRequest().denyAll())
            .oauth2ResourceServer(oauth -> oauth.jwt(jwt -> jwt.decoder(decoder)))
            .build();
    }
}
