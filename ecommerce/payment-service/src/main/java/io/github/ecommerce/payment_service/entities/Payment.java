package io.github.ecommerce.payment_service.entities;

import io.github.ecommerce.payment_service.enums.PaymentMethodEnum;
import io.github.ecommerce.payment_service.enums.PaymentStatusEnum;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.UUID;

public class Payment {
    private final String id;
    private final String orderId;
    private final BigDecimal amount;
    private final PaymentMethodEnum method;
    private PaymentStatusEnum status;
    private final Instant createdAt;
    private Instant updatedAt;

    public Payment(
        String orderId,
        BigDecimal amount,
        PaymentMethodEnum method
    ) {
        this.id = UUID.randomUUID().toString();
        this.orderId = orderId;
        this.amount = amount;
        this.method = method;
        this.status = PaymentStatusEnum.PENDING;
        this.createdAt = Instant.now();
        this.updatedAt = this.createdAt;
    }

    public String getId() {
        return id;
    }

    public String getOrderId() {
        return orderId;
    }

    public BigDecimal getAmount() {
        return amount;
    }

    public PaymentMethodEnum getMethod() {
        return method;
    }

    public PaymentStatusEnum getStatus() {
        return status;
    }

    public Instant getCreatedAt() {
        return createdAt;
    }

    public Instant getUpdatedAt() {
        return updatedAt;
    }

    public void complete() {
        this.status = PaymentStatusEnum.COMPLETED;
        this.updatedAt = Instant.now();
    }

    public void fail() {
        this.status = PaymentStatusEnum.FAILED;
        this.updatedAt = Instant.now();
    }
}