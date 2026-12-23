package io.github.ecommerce.payment_service;

import io.github.ecommerce.payment_service.entities.Payment;
import io.github.ecommerce.payment_service.exceptions.models.BusinessException;
import io.github.ecommerce.payment_service.enums.PaymentMethodEnum;
import io.github.ecommerce.payment_service.enums.PaymentStatusEnum;
import org.junit.jupiter.api.Test;
import java.math.BigDecimal;
import static org.junit.jupiter.api.Assertions.*;

class PaymentDomainTests {
    @Test
    void providerIntentIsUniqueAndVerifiedTransitionsCannotRegress() {
        var payment = new Payment("order", BigDecimal.TEN, PaymentMethodEnum.PIX);
        payment.registerSaga(java.util.UUID.randomUUID().toString(), "buyer");
        assertTrue(payment.beginCheckout("test"));
        assertFalse(payment.beginCheckout("test"));
        assertThrows(BusinessException.class, payment::cancelPending);
        var now = java.time.Instant.now();
        assertFalse(payment.applyProviderState("order-mp", "payment-mp", "action_required", "waiting_transfer",
            now, PaymentStatusEnum.PENDING, "copy", "qr"));
        assertEquals("copy", payment.getPixCode());
        assertTrue(payment.applyProviderState("order-mp", "payment-mp", "processed", "accredited",
            now.plusSeconds(1), PaymentStatusEnum.COMPLETED, null, null));
        assertNull(payment.getPixCode());
        assertFalse(payment.applyProviderState("order-mp", "payment-mp", "action_required", "waiting_transfer",
            now, PaymentStatusEnum.PENDING, "copy", "qr"));
        assertEquals(PaymentStatusEnum.COMPLETED, payment.getStatus());
        assertTrue(payment.applyProviderState("order-mp", "payment-mp", "refunded", "refunded",
            now.plusSeconds(2), PaymentStatusEnum.REFUNDED, null, null));
        assertFalse(payment.applyProviderState("order-mp", "payment-mp", "refunded", "refunded",
            now.plusSeconds(2), PaymentStatusEnum.REFUNDED, null, null));
        assertEquals(PaymentStatusEnum.REFUNDED, payment.getStatus());
    }

    @Test
    void exhaustedCancellationAttemptsDoNotPreventRefundAfterLateApproval() {
        var payment = new Payment("order", BigDecimal.TEN, PaymentMethodEnum.PIX);
        payment.registerSaga(java.util.UUID.randomUUID().toString(), "buyer");
        payment.beginCheckout("test");
        payment.requestProviderCancellation(java.util.UUID.randomUUID().toString());
        for (int i = 0; i < 5; i++) assertTrue(payment.reserveReversalAttempt("cancel"));
        assertFalse(payment.reserveReversalAttempt("cancel"));
        assertTrue(payment.reserveReversalAttempt("refund"));
    }
    @Test
    void createdPaymentIsPendingAndCancelIsIdempotent() {
        Payment payment = new Payment("order", new BigDecimal("10.00"), PaymentMethodEnum.PIX);
        assertEquals(PaymentStatusEnum.PENDING, payment.getStatus());
        payment.cancelPending();
        var updated = payment.getUpdatedAt();
        payment.cancelPending();
        assertEquals(PaymentStatusEnum.CANCELLED, payment.getStatus());
        assertEquals(updated, payment.getUpdatedAt());
    }

    @Test
    void refusesInvalidAmountsWithoutRounding() {
        assertThrows(BusinessException.class, () ->
            new Payment("order", new BigDecimal("1.001"), PaymentMethodEnum.PIX));
        assertThrows(BusinessException.class, () ->
            new Payment("order", BigDecimal.ZERO, PaymentMethodEnum.PIX));
    }
}
