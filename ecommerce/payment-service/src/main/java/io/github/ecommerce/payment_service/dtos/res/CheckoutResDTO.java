package io.github.ecommerce.payment_service.dtos.res;

import io.github.ecommerce.payment_service.enums.PaymentMethodEnum;
import io.github.ecommerce.payment_service.enums.PaymentStatusEnum;

import java.math.BigDecimal;

public record CheckoutResDTO(
    String id, String orderId, BigDecimal amount, String currency, PaymentMethodEnum method,
    PaymentStatusEnum status, boolean checkoutStarted, boolean cancellationPending,
    String providerOrderId, String providerPaymentId, String providerStatus,
    String providerStatusDetail, String pixCode, String pixQrCodeBase64
) {}
