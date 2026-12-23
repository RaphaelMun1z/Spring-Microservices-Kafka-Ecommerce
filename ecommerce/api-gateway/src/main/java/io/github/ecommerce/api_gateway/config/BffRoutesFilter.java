package io.github.ecommerce.api_gateway.config;

import org.springframework.context.annotation.Profile;
import org.springframework.core.Ordered;
import org.springframework.core.annotation.Order;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Component;
import org.springframework.web.server.ServerWebExchange;
import org.springframework.web.server.WebFilter;
import org.springframework.web.server.WebFilterChain;
import org.springframework.web.util.UriComponentsBuilder;
import reactor.core.publisher.Mono;

@Component
@Profile("!local")
@Order(Ordered.HIGHEST_PRECEDENCE)
class BffRoutesFilter implements WebFilter {
    private static final String PREFIX = "/internal/bff";

    @Override
    public Mono<Void> filter(ServerWebExchange exchange, WebFilterChain chain) {
        var request = exchange.getRequest();
        String path = request.getURI().getRawPath();
        if (!path.startsWith(PREFIX + "/")) return chain.filter(exchange);

        String apiPath = path.substring(PREFIX.length());
        if (!(apiPath.equals("/api/orders") || apiPath.startsWith("/api/orders/") ||
              apiPath.matches("/api/payments/orders/[^/]+/checkout") ||
              apiPath.equals("/api/customers/me") || apiPath.startsWith("/api/customers/me/"))) {
            exchange.getResponse().setStatusCode(HttpStatus.NOT_FOUND);
            return exchange.getResponse().setComplete();
        }
        // Rewrite before Spring Security so the original API scopes and routing apply.
        var uri = UriComponentsBuilder.fromUri(request.getURI()).replacePath(apiPath).build(true).toUri();
        exchange.getResponse().beforeCommit(() -> {
            exchange.getResponse().getHeaders().set("X-Ecommerce-Protected-Gateway", "true");
            return Mono.empty();
        });
        return chain.filter(exchange.mutate().request(request.mutate().uri(uri).build()).build());
    }
}
