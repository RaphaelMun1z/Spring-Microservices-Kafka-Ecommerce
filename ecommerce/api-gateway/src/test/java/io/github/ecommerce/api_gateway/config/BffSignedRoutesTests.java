package io.github.ecommerce.api_gateway.config;

import com.nimbusds.jose.JOSEObjectType;
import com.nimbusds.jose.JWSAlgorithm;
import com.nimbusds.jose.JWSHeader;
import com.nimbusds.jose.crypto.RSASSASigner;
import com.nimbusds.jose.jwk.RSAKey;
import com.nimbusds.jose.jwk.gen.RSAKeyGenerator;
import com.nimbusds.jwt.JWTClaimsSet;
import com.nimbusds.jwt.SignedJWT;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.Date;
import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.cloud.gateway.filter.GatewayFilterChain;
import org.springframework.cloud.gateway.filter.GlobalFilter;
import org.springframework.cloud.gateway.route.Route;
import org.springframework.context.ApplicationContext;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Import;
import org.springframework.core.Ordered;
import org.springframework.http.HttpStatus;
import org.springframework.security.oauth2.jwt.NimbusReactiveJwtDecoder;
import org.springframework.security.oauth2.jwt.ReactiveJwtDecoder;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.reactive.server.WebTestClient;
import org.springframework.web.server.ServerWebExchange;
import reactor.core.publisher.Mono;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.when;
import static org.springframework.cloud.gateway.support.ServerWebExchangeUtils.GATEWAY_ROUTE_ATTR;

@SpringBootTest
@ActiveProfiles("dev")
@Import(BffSignedRoutesTests.FixtureConfig.class)
class BffSignedRoutesTests {
    private static final String ISSUER = "https://issuer.example";
    private static final String AUDIENCE = "https://ecommerce.example.invalid/api";
    @Autowired ApplicationContext context;
    @Autowired RouteProbe probe;
    @MockitoBean ReactiveJwtDecoder decoder;

    @Test
    void signedJwtMustPassAuthenticationAndScopeChecksBeforeActualRouteSelection() throws Exception {
        RSAKey key = new RSAKeyGenerator(2048).generate();
        RSAKey wrongKey = new RSAKeyGenerator(2048).generate();
        var verifier = NimbusReactiveJwtDecoder.withPublicKey(key.toRSAPublicKey()).validateType(false).build();
        verifier.setJwtValidator(SecurityConfig.tokenValidator(ISSUER, AUDIENCE));
        when(decoder.decode(anyString())).thenAnswer(invocation -> verifier.decode(invocation.getArgument(0)));
        var client = WebTestClient.bindToApplicationContext(context).build();

        String orderPath = "/internal/bff/api/orders";
        client.post().uri(orderPath).exchange().expectStatus().isUnauthorized();
        for (String invalid : List.of(
            token(wrongKey, ISSUER, AUDIENCE, "orders.write", Instant.now().plusSeconds(120)),
            token(key, ISSUER, "https://other-api.example", "orders.write", Instant.now().plusSeconds(120)),
            token(key, "https://other-issuer.example", AUDIENCE, "orders.write", Instant.now().plusSeconds(120)),
            token(key, ISSUER, AUDIENCE, "orders.write", Instant.now().minusSeconds(120)))) {
            client.post().uri(orderPath).headers(headers -> headers.setBearerAuth(invalid))
                .exchange().expectStatus().isUnauthorized();
        }
        String writer = token(key, ISSUER, AUDIENCE, "orders.write", Instant.now().plusSeconds(120));
        String customerReader = token(key, ISSUER, AUDIENCE, "customers.read", Instant.now().plusSeconds(120));
        client.post().uri(orderPath).headers(headers -> headers.setBearerAuth(customerReader))
            .exchange().expectStatus().isForbidden();
        client.get().uri("/internal/bff/api/customers/me").headers(headers -> headers.setBearerAuth(writer))
            .exchange().expectStatus().isForbidden();
        client.get().uri("/internal/bff/api/orders/instance").headers(headers -> headers.setBearerAuth(writer))
            .exchange().expectStatus().isForbidden();
        assertTrue(probe.forwarded.isEmpty(), "Denied requests must not select a downstream route");

        client.post().uri(orderPath).headers(headers -> headers.setBearerAuth(writer))
            .exchange().expectStatus().isOk().expectHeader().valueEquals("X-Ecommerce-Protected-Gateway", "true")
            .expectBody(String.class).isEqualTo("order-service|POST|/api/orders");
        client.get().uri("/internal/bff/api/customers/me").headers(headers -> headers.setBearerAuth(customerReader))
            .exchange().expectStatus().isOk().expectHeader().valueEquals("X-Ecommerce-Protected-Gateway", "true")
            .expectBody(String.class).isEqualTo("customer-service|GET|/api/customers/me");
        String checkout = "/internal/bff/api/payments/orders/order-id/checkout";
        client.post().uri(checkout).exchange().expectStatus().isUnauthorized();
        client.post().uri(checkout).headers(headers -> headers.setBearerAuth(customerReader))
            .exchange().expectStatus().isForbidden();
        client.post().uri(checkout).headers(headers -> headers.setBearerAuth(writer))
            .exchange().expectStatus().isOk().expectHeader().valueEquals("X-Ecommerce-Protected-Gateway", "true")
            .expectBody(String.class).isEqualTo("payment-service|POST|/api/payments/orders/order-id/checkout");
        client.get().uri(checkout).headers(headers -> headers.setBearerAuth(writer))
            .exchange().expectStatus().isForbidden();
        client.post().uri("/internal/bff/api/payments/webhooks/mercado-pago")
            .headers(headers -> headers.setBearerAuth(writer)).exchange().expectStatus().isNotFound();
        client.post().uri("/api/payments/webhooks/mercado-pago").exchange().expectStatus().isOk();
        assertEquals(List.of("order-service", "customer-service", "payment-service", "payment-service"), probe.forwarded);
    }

    private String token(RSAKey key, String issuer, String audience, String scope, Instant expires) throws Exception {
        var claims = new JWTClaimsSet.Builder().issuer(issuer).audience(audience).subject("buyer")
            .claim("client_id", "mobile-shop").claim("scope", List.of(scope))
            .expirationTime(Date.from(expires)).build();
        var jwt = new SignedJWT(new JWSHeader.Builder(JWSAlgorithm.RS256)
            .type(new JOSEObjectType("at+jwt")).build(), claims);
        jwt.sign(new RSASSASigner(key));
        return jwt.serialize();
    }

    @TestConfiguration
    static class FixtureConfig {
        @Bean
        RouteProbe routeProbe() {
            return new RouteProbe();
        }
    }

    // Stop after real Gateway route selection, before the network transport.
    static class RouteProbe implements GlobalFilter, Ordered {
        private final List<String> forwarded = new CopyOnWriteArrayList<>();

        @Override
        public Mono<Void> filter(ServerWebExchange exchange, GatewayFilterChain chain) {
            Route route = exchange.getRequiredAttribute(GATEWAY_ROUTE_ATTR);
            forwarded.add(route.getId());
            var request = exchange.getRequest();
            String body = route.getId() + "|" + request.getMethod() + "|" + request.getURI().getRawPath();
            var response = exchange.getResponse();
            response.setStatusCode(HttpStatus.OK);
            response.getHeaders().setContentType(org.springframework.http.MediaType.TEXT_PLAIN);
            return response.writeWith(Mono.just(response.bufferFactory().wrap(body.getBytes(StandardCharsets.UTF_8))));
        }

        @Override
        public int getOrder() {
            return Ordered.HIGHEST_PRECEDENCE;
        }
    }
}
