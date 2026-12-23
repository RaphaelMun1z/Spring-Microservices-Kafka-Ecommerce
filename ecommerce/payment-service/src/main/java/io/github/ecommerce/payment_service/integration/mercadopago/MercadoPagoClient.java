package io.github.ecommerce.payment_service.integration.mercadopago;

import io.github.ecommerce.payment_service.dtos.req.StartCheckoutReqDTO;
import io.github.ecommerce.payment_service.entities.Payment;
import io.github.ecommerce.payment_service.enums.PaymentMethodEnum;
import io.github.ecommerce.payment_service.exceptions.models.BusinessException;
import io.github.ecommerce.payment_service.exceptions.models.ExternalServiceException;
import org.springframework.stereotype.Component;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

import java.io.IOException;
import java.net.URI;
import java.net.URLEncoder;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.time.Instant;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;

@Component
public class MercadoPagoClient {
    private static final String ORDERS = "https://api.mercadopago.com/v1/orders";
    private final MercadoPagoConfig config;
    private final JsonMapper json;
    private final HttpClient http;

    public MercadoPagoClient(MercadoPagoConfig config, JsonMapper json) {
        this.config = config;
        this.json = json;
        this.http = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(5))
            .followRedirects(HttpClient.Redirect.NEVER).build();
    }

    public static void validateCheckout(Payment payment, StartCheckoutReqDTO request) {
        switch (payment.getMethod()) {
            case PIX -> {
                if (request.cardToken() != null || request.paymentMethodId() != null || request.installments() != null)
                    throw new BusinessException("Pix não recebe dados de cartão.");
            }
            case CREDIT_CARD -> {
                if (request.cardToken() == null || !request.cardToken().matches("[a-zA-Z0-9_-]{32,33}") ||
                    request.paymentMethodId() == null || request.installments() == null ||
                    request.installments() < 1 || request.installments() > 36)
                    throw new BusinessException("Token, bandeira e parcelas são obrigatórios.");
            }
            default -> throw new BusinessException("Método ainda indisponível no Checkout Transparente.");
        }
    }

    static Map<String, Object> createBody(Payment payment, StartCheckoutReqDTO request) {
        validateCheckout(payment, request);
        String amount = payment.getAmount().toPlainString();
        Map<String, Object> method = payment.getMethod() == PaymentMethodEnum.PIX
            ? Map.of("id", "pix", "type", "bank_transfer")
            : Map.of("id", request.paymentMethodId(), "type", "credit_card",
                     "token", request.cardToken(), "installments", request.installments());
        var body = new LinkedHashMap<String, Object>();
        body.put("type", "online");
        body.put("processing_mode", "automatic");
        body.put("external_reference", payment.getId());
        body.put("total_amount", amount);
        body.put("payer", Map.of("email", request.email()));
        body.put("transactions", Map.of("payments", List.of(Map.of("amount", amount, "payment_method", method))));
        if (request.state() != null) body.put("config", Map.of("location", Map.of("state_id", request.state())));
        return body;
    }

    public MercadoPagoOrder create(Payment payment, StartCheckoutReqDTO request) {
        var response = send("POST", ORDERS, payment.getId(), json.writeValueAsString(createBody(payment, request)));
        String id = MercadoPagoOrder.field(response, "id");
        if (MercadoPagoOrder.validId(id)) return get(id);
        // HTTP 402 can mean the order was created but processing was refused.
        // Resolve the exact resource before reporting the rejection.
        return findByReference(payment.getId(), payment.getCheckoutStartedAt()).orElseThrow(MercadoPagoClient::failure);
    }

    public MercadoPagoOrder get(String id) {
        if (!MercadoPagoOrder.validId(id)) throw failure();
        MercadoPagoOrder result = MercadoPagoOrder.parse(send("GET", ORDERS + "/" + id, null, null));
        if (!id.equals(result.id())) throw failure();
        return result;
    }

    /** The Orders API reference specifies GET /v1/orders with RFC3339 date filters. */
    public Optional<MercadoPagoOrder> findByReference(String reference, Instant attemptStartedAt) {
        Instant now = Instant.now();
        Instant begin = attemptStartedAt.minus(Duration.ofMinutes(5));
        Instant end = begin.plus(Duration.ofDays(29));
        if (end.isAfter(now)) end = now;
        String query = "?begin_date=" + encode(begin.toString()) + "&end_date=" + encode(end.toString()) +
            "&external_reference=" + encode(reference) + "&type=online&page=1&page_size=2";
        var results = send("GET", ORDERS + query, null, null).path("data");
        if (!results.isArray() || results.size() > 1) throw failure();
        if (results.isEmpty()) return Optional.empty();
        if (!reference.equals(MercadoPagoOrder.field(results.get(0), "external_reference"))) throw failure();
        return Optional.of(get(MercadoPagoOrder.field(results.get(0), "id")));
    }

    public MercadoPagoOrder cancel(String id, String key) {
        return reverse(id, key, "cancel");
    }

    public MercadoPagoOrder refund(String id, String key) {
        return reverse(id, key, "refund");
    }

    private MercadoPagoOrder reverse(String id, String key, String operation) {
        if (!MercadoPagoOrder.validId(id)) throw failure();
        send("POST", ORDERS + "/" + id + "/" + operation, key, "{}");
        return get(id);
    }

    private JsonNode send(String method, String url, String key, String body) {
        config.requireEnabled();
        try {
            var request = HttpRequest.newBuilder(URI.create(url)).timeout(Duration.ofSeconds(10))
                .header("Authorization", "Bearer " + config.accessToken()).header("Accept", "application/json");
            if (key != null) request.header("X-Idempotency-Key", key);
            if (body != null) request.header("Content-Type", "application/json");
            var response = http.send(request.method(method, body == null ? HttpRequest.BodyPublishers.noBody() :
                HttpRequest.BodyPublishers.ofString(body)).build(), HttpResponse.BodyHandlers.ofString());
            boolean createdButRejected = "POST".equals(method) && ORDERS.equals(url) && response.statusCode() == 402;
            if (!createdButRejected && (response.statusCode() < 200 || response.statusCode() >= 300)) {
                throw new ExternalServiceException("Mercado Pago HTTP " + response.statusCode());
            }
            return response.body().isBlank() ? json.createObjectNode() : json.readTree(response.body());
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw failure();
        } catch (IOException | IllegalArgumentException e) {
            throw failure();
        } catch (tools.jackson.core.JacksonException e) {
            throw failure();
        }
    }

    private static String encode(String value) {
        return URLEncoder.encode(value, StandardCharsets.UTF_8);
    }

    private static ExternalServiceException failure() {
        return new ExternalServiceException("Não foi possível confirmar a operação no Mercado Pago.");
    }
}
