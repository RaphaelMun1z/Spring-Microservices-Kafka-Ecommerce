package io.github.ecommerce.payment_service.integration.mercadopago;

import io.github.ecommerce.payment_service.entities.Payment;
import io.github.ecommerce.payment_service.enums.PaymentMethodEnum;
import io.github.ecommerce.payment_service.enums.PaymentStatusEnum;
import io.github.ecommerce.payment_service.exceptions.models.ExternalServiceException;
import tools.jackson.databind.JsonNode;

import java.math.BigDecimal;
import java.time.Instant;

/** Selected fields from an authenticated GET, without card token or payer data. */
public record MercadoPagoOrder(
    String id, String reference, String sellerId, String country, String currency, String type,
    String status, String detail, BigDecimal total, BigDecimal paid, Instant updatedAt,
    String transactionId, String transactionStatus, String transactionDetail,
    BigDecimal transactionAmount, BigDecimal transactionPaid, String methodId, String methodType,
    String pixCode, String pixQrCodeBase64
) {
    public static MercadoPagoOrder parse(JsonNode json) {
        try {
            var payments = json.path("transactions").path("payments");
            if ((!payments.isMissingNode() && !payments.isArray()) || payments.size() > 1) throw invalid();
            var payment = payments.path(0);
            var method = payment.path("payment_method");
            String updated = field(json, "last_updated_date");
            String currency = field(json, "currency_id");
            String alternativeCurrency = field(json, "currency");
            if (currency != null && alternativeCurrency != null && !currency.equals(alternativeCurrency)) throw invalid();
            if (currency == null) currency = alternativeCurrency;
            return new MercadoPagoOrder(field(json, "id"), field(json, "external_reference"),
                field(json, "user_id"), field(json, "country_code"), currency,
                field(json, "type"), field(json, "status"), field(json, "status_detail"),
                amount(json, "total_amount"), amount(json, "total_paid_amount"),
                updated == null ? null : Instant.parse(updated),
                field(payment, "id"), field(payment, "status"), field(payment, "status_detail"),
                amount(payment, "amount"), amount(payment, "paid_amount"),
                field(method, "id"), field(method, "type"),
                field(method, "qr_code"), field(method, "qr_code_base64"));
        } catch (RuntimeException e) {
            throw invalid();
        }
    }

    public PaymentStatusEnum verify(Payment payment, MercadoPagoConfig config) {
        if (!validId(id) || !payment.getId().equals(reference) || !config.sellerId().equals(sellerId) ||
            !"BRA".equals(country) || (currency != null && !"BRL".equals(currency)) ||
            !"online".equals(type) || !sameAmount(total, payment.getAmount()) || status == null ||
            status.length() > 40 || (detail != null && detail.length() > 100) ||
            (config.mode().equals("test") != id.startsWith("ORDTST"))) {
            throw invalid();
        }
        if (transactionId == null && (transactionAmount != null || transactionStatus != null)) throw invalid();
        if (transactionId != null) {
            boolean methodMatches = payment.getMethod() == PaymentMethodEnum.PIX
                ? "pix".equals(methodId) && "bank_transfer".equals(methodType)
                : payment.getMethod() == PaymentMethodEnum.CREDIT_CARD && "credit_card".equals(methodType);
            if (!transactionId.matches("[A-Za-z0-9_-]{1,64}") || !methodMatches ||
                !sameAmount(transactionAmount, payment.getAmount())) throw invalid();
        }
        if ("processed".equals(status) && "accredited".equals(detail)) {
            if (transactionId == null || !"processed".equals(transactionStatus) ||
                !"accredited".equals(transactionDetail) || !sameAmount(paid, payment.getAmount()) ||
                !sameAmount(transactionPaid, payment.getAmount())) throw invalid();
            return PaymentStatusEnum.COMPLETED;
        }
        return switch (status) {
            case "failed" -> terminal(PaymentStatusEnum.FAILED, "failed");
            case "canceled", "expired" -> terminal(PaymentStatusEnum.CANCELLED, "canceled", "expired");
            case "refunded" -> {
                if (transactionId == null || !"refunded".equals(transactionStatus)) throw invalid();
                yield PaymentStatusEnum.REFUNDED;
            }
            case "charged_back", "processed" -> payment.getStatus() == PaymentStatusEnum.COMPLETED
                ? PaymentStatusEnum.COMPLETED : PaymentStatusEnum.PENDING;
            default -> PaymentStatusEnum.PENDING;
        };
    }

    private PaymentStatusEnum terminal(PaymentStatusEnum result, String... allowed) {
        if (transactionId != null && !java.util.Arrays.asList(allowed).contains(transactionStatus)) throw invalid();
        if ((paid != null && paid.signum() != 0) || (transactionPaid != null && transactionPaid.signum() != 0))
            throw invalid();
        return result;
    }

    static boolean validId(String id) {
        return id != null && id.matches("ORD[A-Za-z0-9_-]{1,61}");
    }

    static String field(JsonNode node, String name) {
        var value = node.path(name);
        return value.isTextual() || value.isNumber() ? value.asText() : null;
    }

    private static BigDecimal amount(JsonNode node, String name) {
        String value = field(node, name);
        return value == null ? null : new BigDecimal(value);
    }

    private static boolean sameAmount(BigDecimal left, BigDecimal right) {
        return left != null && left.compareTo(right) == 0;
    }

    private static ExternalServiceException invalid() {
        return new ExternalServiceException("Resposta Mercado Pago incompatível com o pagamento.");
    }
}
