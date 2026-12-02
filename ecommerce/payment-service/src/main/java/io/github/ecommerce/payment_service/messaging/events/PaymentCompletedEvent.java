package io.github.ecommerce.payment_service.messaging.events;

import java.math.BigDecimal;
import java.time.Instant;

public record PaymentCompletedEvent(
    String eventId,
    String orderId,
    String paymentId,
    BigDecimal amount,
    String paymentMethod,
    Instant completedAt
) {
}