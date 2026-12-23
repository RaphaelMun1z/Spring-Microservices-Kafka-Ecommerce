package io.github.ecommerce.api_gateway;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.ApplicationContext;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.cloud.gateway.route.RouteLocator;
import org.springframework.test.context.ActiveProfiles;

import java.time.Duration;
import java.util.Map;
import java.util.stream.Collectors;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;
import org.springframework.mock.http.server.reactive.MockServerHttpRequest;
import org.springframework.mock.web.server.MockServerWebExchange;
import org.springframework.test.web.reactive.server.WebTestClient;
import reactor.core.publisher.Mono;

@SpringBootTest
@ActiveProfiles({"k8s", "local"})
class KubernetesRoutesTests {

    @Autowired
    RouteLocator routes;
    @Autowired
    ApplicationContext context;

    @Test
    void localProfileDoesNotRouteProtectedBffOperations() {
        WebTestClient.bindToApplicationContext(context).build().post().uri("/internal/bff/api/orders")
            .header("Authorization", "Bearer fixture").bodyValue("{}").exchange()
            .expectStatus().isNotFound().expectHeader().doesNotExist("X-Ecommerce-Protected-Gateway");
    }

    @Test
    void routesUseServiceDnsForApisAndDocumentation() {
        var byId = routes.getRoutes().collectList().block(Duration.ofSeconds(5))
            .stream().collect(Collectors.toMap(route -> route.getId(),
                route -> route.getUri().toString()));

        assertEquals(Map.of(
            "product-service", "http://product-service-http:8150",
            "product-service-docs", "http://product-service-http:8150",
            "customer-service", "http://customer-service-http:8100",
            "customer-service-docs", "http://customer-service-http:8100",
            "order-service", "http://order-service-http:8300",
            "inventory-service", "http://inventory-service-http:8200",
            "payment-service", "http://payment-service-http:8400",
            "order-service-docs", "http://order-service-http:8300",
            "inventory-service-docs", "http://inventory-service-http:8200",
            "payment-service-docs", "http://payment-service-http:8400"
        ), byId);
        var orderRoute = routes.getRoutes().filter(route -> route.getId().equals("product-service"))
            .next().block(Duration.ofSeconds(5));
        var exchange = MockServerWebExchange.from(MockServerHttpRequest.get("/api/products").build());
        assertTrue(Boolean.TRUE.equals(Mono.from(orderRoute.getPredicate().apply(exchange)).block(Duration.ofSeconds(5))));
    }
}
