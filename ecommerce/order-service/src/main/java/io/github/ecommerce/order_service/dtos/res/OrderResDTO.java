package io.github.ecommerce.order_service.dtos.res;

import io.github.ecommerce.order_service.enums.OrderStatusEnum;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;

public record OrderResDTO(
    String id,
    List<OrderItemResDTO> items,
    BigDecimal totalAmount,
    OrderStatusEnum status,
    Instant createdAt,
    Instant updatedAt
) {
}