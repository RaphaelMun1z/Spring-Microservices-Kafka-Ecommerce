package io.github.ecommerce.bff;

import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import java.net.URI;
import org.springframework.http.HttpMethod;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientException;
import org.springframework.web.server.ResponseStatusException;

@RestController
class ApiController {
    private final BffProperties config;
    private final RestClient http;
    private final OAuthSession oauthSession;

    ApiController(BffProperties config, RestClient http, OAuthSession oauthSession) {
        this.config = config;
        this.http = http;
        this.oauthSession = oauthSession;
    }

    @GetMapping({"/api/products", "/api/products/{id}", "/api/categories", "/api/inventory/availability/{id}",
        "/api/product-families", "/api/product-families/{id}", "/api/product-families/{id}/variants"})
    ResponseEntity<byte[]> catalog(HttpServletRequest request) {
        return forward(request, null, null);
    }

    @GetMapping({"/api/orders", "/api/orders/{id}", "/api/payments/orders/{id}/checkout"})
    ResponseEntity<byte[]> order(HttpServletRequest request, HttpServletResponse response, Authentication authentication) {
        return forward(request, null, accessToken(request, response, authentication));
    }

    @PostMapping({"/api/orders", "/api/orders/quote", "/api/orders/{id}/cancel", "/api/payments/orders/{id}/checkout"})
    ResponseEntity<byte[]> changeOrder(HttpServletRequest request, HttpServletResponse response, Authentication authentication,
                                       @RequestBody(required = false) byte[] body) {
        return forward(request, body, accessToken(request, response, authentication));
    }

    @GetMapping({"/api/customers/me", "/api/customers/me/addresses", "/api/customers/me/addresses/{id}"})
    ResponseEntity<byte[]> customer(HttpServletRequest request, HttpServletResponse response, Authentication authentication) {
        return forward(request, null, accessToken(request, response, authentication));
    }

    @PutMapping({"/api/customers/me", "/api/customers/me/addresses/{id}"})
    ResponseEntity<byte[]> updateCustomer(HttpServletRequest request, HttpServletResponse response, Authentication authentication,
                                         @RequestBody byte[] body) {
        return forward(request, body, accessToken(request, response, authentication));
    }

    @PostMapping({"/api/customers/me/addresses", "/api/customers/me/addresses/{id}/archive"})
    ResponseEntity<byte[]> changeCustomerAddress(HttpServletRequest request, HttpServletResponse response, Authentication authentication,
                                                @RequestBody(required = false) byte[] body) {
        return forward(request, body, accessToken(request, response, authentication));
    }

    private String accessToken(HttpServletRequest request, HttpServletResponse response, Authentication authentication) {
        String token = oauthSession.accessToken(request, response, authentication);
        if (token == null) throw new ResponseStatusException(HttpStatus.UNAUTHORIZED);
        return token;
    }

    private ResponseEntity<byte[]> forward(HttpServletRequest request, byte[] body, String token) {
        String query = request.getQueryString() == null ? "" : "?" + request.getQueryString();
        try {
            String prefix = token == null ? "" : "/internal/bff";
            var outgoing = http.method(HttpMethod.valueOf(request.getMethod()))
                .uri(URI.create(config.gatewayUrl() + prefix + request.getRequestURI() + query))
                .accept(MediaType.APPLICATION_JSON);
            if (token != null) outgoing.headers(headers -> headers.setBearerAuth(token));
            if (request.getHeader("Idempotency-Key") != null) outgoing.header("Idempotency-Key", request.getHeader("Idempotency-Key"));
            if (body != null) outgoing.contentType(MediaType.APPLICATION_JSON).body(body);
            return outgoing.exchange((req, res) -> {
                if (token != null && !"true".equals(res.getHeaders().getFirst("X-Ecommerce-Protected-Gateway"))) {
                    throw new ResponseStatusException(HttpStatus.SERVICE_UNAVAILABLE, "Gateway protegido obrigatório");
                }
                return ResponseEntity.status(res.getStatusCode())
                    .contentType(res.getHeaders().getContentType() == null ? MediaType.APPLICATION_JSON : res.getHeaders().getContentType())
                    .headers(headers -> {
                        if (res.getHeaders().getCacheControl() != null)
                            headers.setCacheControl(res.getHeaders().getCacheControl());
                    })
                    .body(res.getBody().readAllBytes());
            });
        } catch (RestClientException ex) {
            throw new ResponseStatusException(HttpStatus.BAD_GATEWAY);
        }
    }
}
