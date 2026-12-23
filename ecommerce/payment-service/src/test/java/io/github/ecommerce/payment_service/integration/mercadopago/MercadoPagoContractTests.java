package io.github.ecommerce.payment_service.integration.mercadopago;

import io.github.ecommerce.payment_service.dtos.req.StartCheckoutReqDTO;
import io.github.ecommerce.payment_service.entities.Payment;
import io.github.ecommerce.payment_service.enums.PaymentMethodEnum;
import io.github.ecommerce.payment_service.enums.PaymentStatusEnum;
import io.github.ecommerce.payment_service.exceptions.models.BusinessException;
import io.github.ecommerce.payment_service.exceptions.models.ExternalServiceException;
import org.junit.jupiter.api.Test;
import org.springframework.mock.env.MockEnvironment;
import tools.jackson.databind.json.JsonMapper;

import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;
import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.HexFormat;
import java.util.UUID;
import static org.junit.jupiter.api.Assertions.*;

class MercadoPagoContractTests {
    private final JsonMapper json = JsonMapper.builder().build();
    private final MercadoPagoConfig config = new MercadoPagoConfig("test", "fixture-token", "fixture-secret",
        "12345", "", "", "", new MockEnvironment());

    @Test
    void pixRequestUsesAuthoritativeAmountAndPaymentReference() {
        var payment = payment(PaymentMethodEnum.PIX);
        var body = json.valueToTree(MercadoPagoClient.createBody(payment,
            new StartCheckoutReqDTO("fixture@example.com", null, null, null, "BR-SP")));
        assertEquals("50.00", body.path("total_amount").asText());
        assertEquals(payment.getId(), body.path("external_reference").asText());
        assertEquals("automatic", body.path("processing_mode").asText());
        assertEquals("pix", body.at("/transactions/payments/0/payment_method/id").asText());
        assertEquals("bank_transfer", body.at("/transactions/payments/0/payment_method/type").asText());
        assertFalse(body.at("/transactions/payments/0/payment_method/token").isValueNode());
    }

    @Test
    void cardUsesOnlyProviderTokenAndInstallments() {
        var payment = payment(PaymentMethodEnum.CREDIT_CARD);
        var body = json.valueToTree(MercadoPagoClient.createBody(payment,
            new StartCheckoutReqDTO("fixture@example.com", "visa", "abcdefghijklmnopqrstuvwxyz012345", 3, null)));
        assertEquals("credit_card", body.at("/transactions/payments/0/payment_method/type").asText());
        assertEquals("abcdefghijklmnopqrstuvwxyz012345", body.at("/transactions/payments/0/payment_method/token").asText());
        assertEquals(3, body.at("/transactions/payments/0/payment_method/installments").asInt());
        assertThrows(BusinessException.class, () -> MercadoPagoClient.validateCheckout(payment,
            new StartCheckoutReqDTO("fixture@example.com", "visa", "1234567890123456", 1, null)));
        assertThrows(BusinessException.class, () -> MercadoPagoClient.validateCheckout(payment(PaymentMethodEnum.BANK_SLIP),
            new StartCheckoutReqDTO("fixture@example.com", null, null, null, null)));
    }

    @Test
    void verifiedPixPendingApprovalAndRefundRejectMismatches() {
        var payment = payment(PaymentMethodEnum.PIX);
        String raw = """
            {"id":"ORDTSTfixture123","user_id":"12345","country_code":"BRA","type":"online",
             "external_reference":"%s","total_amount":"50.00","total_paid_amount":"50.00",
             "status":"processed","status_detail":"accredited",
             "transactions":{"payments":[{"id":"PAYfixture","amount":"50.00","paid_amount":"50.00",
              "status":"processed","status_detail":"accredited","payment_method":{"id":"pix","type":"bank_transfer"}}]}}
            """.formatted(payment.getId());
        assertEquals(PaymentStatusEnum.COMPLETED, MercadoPagoOrder.parse(json.readTree(raw)).verify(payment, config));
        assertEquals(PaymentStatusEnum.PENDING, MercadoPagoOrder.parse(json.readTree(
            raw.replace("processed", "action_required").replace("accredited", "waiting_transfer"))).verify(payment, config));
        assertEquals(PaymentStatusEnum.REFUNDED, MercadoPagoOrder.parse(json.readTree(
            raw.replace("processed", "refunded").replace("accredited", "refunded"))).verify(payment, config));
        assertThrows(ExternalServiceException.class, () -> MercadoPagoOrder.parse(json.readTree(raw.replace("BRA", "ARG"))).verify(payment, config));
        assertThrows(ExternalServiceException.class, () -> MercadoPagoOrder.parse(json.readTree(raw.replace("50.00", "49.00"))).verify(payment, config));
        assertThrows(ExternalServiceException.class, () -> MercadoPagoOrder.parse(json.readTree(raw.replace(payment.getId(), "another"))).verify(payment, config));
        assertThrows(ExternalServiceException.class, () -> MercadoPagoOrder.parse(json.readTree(raw.replace("12345", "12346"))).verify(payment, config));
        assertThrows(ExternalServiceException.class, () -> MercadoPagoOrder.parse(json.readTree(
            raw.replace("processed", "canceled").replace("accredited", "canceled"))).verify(payment, config));
        assertEquals(PaymentStatusEnum.CANCELLED, MercadoPagoOrder.parse(json.readTree(
            raw.replace("processed", "canceled").replace("accredited", "canceled")
                .replace("\"total_paid_amount\":\"50.00\"", "\"total_paid_amount\":\"0.00\"")
                .replace("\"paid_amount\":\"50.00\"", "\"paid_amount\":\"0.00\""))).verify(payment, config));
    }

    @Test
    void signedWebhookPreservesResourceCaseAndRejectsReplayOrTampering() throws Exception {
        Instant now = Instant.parse("2026-12-21T05:00:00Z");
        String id = "ORDTSTfixture123";
        String ts = Long.toString(now.toEpochMilli());
        Mac mac = Mac.getInstance("HmacSHA256");
        mac.init(new SecretKeySpec("fixture-secret".getBytes(StandardCharsets.UTF_8), "HmacSHA256"));
        String digest = HexFormat.of().formatHex(mac.doFinal(
            ("id:" + id + ";request-id:req-fixture;ts:" + ts + ";").getBytes(StandardCharsets.UTF_8)));
        String signature = "ts=" + ts + ",v1=" + digest;
        assertTrue(WebhookSignature.valid(id, "req-fixture", signature, "fixture-secret", now));
        assertFalse(WebhookSignature.valid(id + "x", "req-fixture", signature, "fixture-secret", now));
        assertFalse(WebhookSignature.valid(id, "req-other", signature, "fixture-secret", now));
        assertFalse(WebhookSignature.valid(id, "req-fixture", signature, "fixture-secret", now.plusSeconds(301)));
        assertFalse(WebhookSignature.valid(id, "req-fixture", signature + ",v1=" + digest, "fixture-secret", now));
    }

    private Payment payment(PaymentMethodEnum method) {
        var result = new Payment(UUID.randomUUID().toString(), new BigDecimal("50.00"), method);
        result.registerSaga(UUID.randomUUID().toString(), "buyer");
        result.beginCheckout("test");
        return result;
    }
}
