package io.github.ecommerce.api_gateway.config;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Profile;
import org.springframework.security.config.annotation.web.reactive.EnableWebFluxSecurity;
import org.springframework.http.HttpMethod;
import org.springframework.security.oauth2.core.OAuth2Error;
import org.springframework.security.oauth2.core.OAuth2TokenValidatorResult;
import org.springframework.security.oauth2.jwt.JwtValidators;
import org.springframework.security.config.web.server.ServerHttpSecurity;
import org.springframework.security.oauth2.jwt.NimbusReactiveJwtDecoder;
import org.springframework.security.oauth2.jwt.ReactiveJwtDecoder;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.security.oauth2.core.OAuth2TokenValidator;
import org.springframework.security.oauth2.jwt.JwtIssuerValidator;
import org.springframework.security.oauth2.jwt.JwtTypeValidator;
import org.springframework.security.web.server.SecurityWebFilterChain;
import org.springframework.security.web.server.context.NoOpServerSecurityContextRepository;

@Configuration
@EnableWebFluxSecurity
public class SecurityConfig {
    @Bean
    @Profile("local")
    SecurityWebFilterChain localSecurity(ServerHttpSecurity http) {
        return http.csrf(ServerHttpSecurity.CsrfSpec::disable)
            .authorizeExchange(auth -> auth.anyExchange().permitAll()).build();
    }

    @Bean
    @Profile("!local")
    ReactiveJwtDecoder jwtDecoder(
        @Value("${OIDC_ISSUER_URI}") String issuer,
        @Value("${OIDC_JWKS_URI}") String jwks,
        @Value("${OIDC_AUDIENCE}") String audience) {

        if (issuer.isBlank() || jwks.isBlank() || audience.isBlank()) {
            throw new IllegalArgumentException("OIDC issuer, JWKS e audience obrigatórios.");
        }
        var decoder = NimbusReactiveJwtDecoder.withJwkSetUri(jwks).validateType(false).build();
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
    SecurityWebFilterChain security(ServerHttpSecurity http, ReactiveJwtDecoder decoder) {
        return http.csrf(ServerHttpSecurity.CsrfSpec::disable)
            .securityContextRepository(NoOpServerSecurityContextRepository.getInstance())
            .authorizeExchange(auth -> auth
                .pathMatchers("/actuator/health", "/actuator/health/liveness", "/actuator/health/readiness").permitAll()
                .pathMatchers("/api/*/instance", "/actuator/**", "/docs/**", "/v3/api-docs/**",
                    "/swagger-ui.html", "/swagger-ui/**", "/webjars/**").hasAuthority("SCOPE_ops.read")
                .pathMatchers("/api/products/admin/**", "/api/product-families/admin/**").hasAuthority("SCOPE_catalog.manage")
                .pathMatchers(HttpMethod.POST, "/api/products/*/deactivate").hasAuthority("SCOPE_catalog.manage")
                .pathMatchers(HttpMethod.PUT, "/api/products/*", "/api/products/*/category", "/api/products/*/categories",
                    "/api/categories/*", "/api/categories/*/parent", "/api/product-families/*").hasAuthority("SCOPE_catalog.manage")
                .pathMatchers(HttpMethod.GET, "/api/products", "/api/products/*", "/api/categories", "/api/inventory/availability/*",
                    "/api/product-families", "/api/product-families/*", "/api/product-families/*/variants").permitAll()
                .pathMatchers(HttpMethod.GET, "/api/customers/**").hasAuthority("SCOPE_customers.read")
                .pathMatchers(HttpMethod.PUT, "/api/customers/**").hasAuthority("SCOPE_customers.write")
                .pathMatchers(HttpMethod.POST, "/api/customers/**").hasAuthority("SCOPE_customers.write")
                .pathMatchers("/api/orders/admin/discounts/**").hasAuthority("SCOPE_catalog.manage")
                .pathMatchers("/api/orders/admin/revenue/**").hasAuthority("SCOPE_payment.manage")
                .pathMatchers(HttpMethod.POST, "/api/orders/*/publish").hasAuthority("SCOPE_orders.admin")
                .pathMatchers(HttpMethod.POST, "/api/orders/*/refund").hasAuthority("SCOPE_orders.admin")
                .pathMatchers(HttpMethod.POST, "/api/orders", "/api/orders/quote", "/api/orders/*/cancel").hasAuthority("SCOPE_orders.write")
                .pathMatchers(HttpMethod.GET, "/api/orders", "/api/orders/*").hasAuthority("SCOPE_orders.read")
                .pathMatchers("/api/inventory/**").hasAuthority("SCOPE_inventory.manage")
                .pathMatchers(HttpMethod.POST, "/api/payments/webhooks/mercado-pago").permitAll()
                .pathMatchers(HttpMethod.POST, "/api/payments/orders/*/checkout").hasAuthority("SCOPE_orders.write")
                .pathMatchers(HttpMethod.GET, "/api/payments/orders/*/checkout").hasAuthority("SCOPE_orders.read")
                .pathMatchers("/api/payments/**").hasAuthority("SCOPE_payment.manage")
                .anyExchange().denyAll())
            .oauth2ResourceServer(oauth -> oauth.jwt(jwt -> jwt.jwtDecoder(decoder)))
            .build();
    }
}
