package io.github.ecommerce.payment_service.dtos.res;

import io.github.ecommerce.payment_service.enums.PaymentMethodEnum;
import io.github.ecommerce.payment_service.enums.PaymentStatusEnum;

import java.math.BigDecimal;
import java.time.Instant;

public record PaymentResDTO(
    String id,
    String orderId,
    BigDecimal amount,
    PaymentMethodEnum method,
    PaymentStatusEnum status,
    Instant createdAt,
    Instant updatedAt
) {
}