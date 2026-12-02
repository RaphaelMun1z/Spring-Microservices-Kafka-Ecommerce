package io.github.ecommerce.order_service.dtos.res;

import io.github.ecommerce.order_service.enums.OrderStatusEnum;
import io.github.ecommerce.order_service.enums.PaymentMethodEnum;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;

public record OrderResDTO(
    String id,
    List<OrderItemResDTO> items,
    BigDecimal totalAmount,
    PaymentMethodEnum paymentMethod,
    OrderStatusEnum status,
    Instant createdAt,
    Instant updatedAt
) {
}