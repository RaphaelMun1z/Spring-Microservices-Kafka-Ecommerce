package io.github.ecommerce.api_gateway;

import java.time.Instant;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.ApplicationContext;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Import;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.security.oauth2.jwt.ReactiveJwtDecoder;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.reactive.server.WebTestClient;
import org.springframework.web.reactive.function.server.RouterFunction;
import org.springframework.web.reactive.function.server.RouterFunctions;
import org.springframework.web.reactive.function.server.ServerResponse;
import reactor.core.publisher.Mono;
import static org.mockito.Mockito.when;

@SpringBootTest
@ActiveProfiles("dev")
@Import(BffProtectedRoutesTests.FixtureRoutes.class)
class BffProtectedRoutesTests {
    @Autowired ApplicationContext context;
    @MockitoBean ReactiveJwtDecoder decoder;
    private WebTestClient client;

    @BeforeEach
    void prepare() {
        client = WebTestClient.bindToApplicationContext(context).build();
        when(decoder.decode("writer")).thenReturn(Mono.just(token("writer", "orders.write")));
        when(decoder.decode("reader")).thenReturn(Mono.just(token("reader", "orders.read")));
    }

    @Test
    void internalPathUsesTheOriginalSecurityAndPreservesRequest() {
        String path = "/internal/bff/api/orders?fixture=abc%20def";
        client.post().uri(path).exchange().expectStatus().isUnauthorized()
            .expectHeader().valueEquals("X-Ecommerce-Protected-Gateway", "true");
        client.post().uri(path).header("Authorization", "Bearer reader").exchange()
            .expectStatus().isForbidden();
        client.post().uri(java.net.URI.create(path)).header("Authorization", "Bearer writer")
            .header("Idempotency-Key", "fixture-key").bodyValue("fixture-body").exchange()
            .expectStatus().isOk().expectHeader().valueEquals("X-Ecommerce-Protected-Gateway", "true")
            .expectBody(String.class).isEqualTo("abc def|fixture-key|fixture-body");
        client.post().uri("/api/orders?fixture=abc").header("Authorization", "Bearer writer")
            .header("Idempotency-Key", "fixture-key").bodyValue("fixture-body").exchange()
            .expectStatus().isOk().expectHeader().doesNotExist("X-Ecommerce-Protected-Gateway");
    }

    @Test
    void internalPathCannotExposeOtherServicesOrAdministration() {
        client.post().uri("/internal/bff/api/orders/fixture/publish")
            .header("Authorization", "Bearer writer").exchange().expectStatus().isForbidden();
        client.get().uri("/internal/bff/api/products")
            .header("Authorization", "Bearer reader").exchange().expectStatus().isNotFound()
            .expectHeader().doesNotExist("X-Ecommerce-Protected-Gateway");
    }

    private Jwt token(String value, String scope) {
        return Jwt.withTokenValue(value).header("alg", "RS256").subject("buyer")
            .claim("scope", scope).issuedAt(Instant.now()).expiresAt(Instant.now().plusSeconds(120)).build();
    }

    // Test handler for the same public route, with no downstream network dependency.
    @TestConfiguration
    static class FixtureRoutes {
        @Bean
        RouterFunction<ServerResponse> orderFixture() {
            return RouterFunctions.route().POST("/api/orders", request ->
                request.bodyToMono(String.class).flatMap(body -> ServerResponse.ok().bodyValue(
                    request.queryParam("fixture").orElse("") + "|" +
                    request.headers().firstHeader("Idempotency-Key") + "|" + body))).build();
        }
    }
}
