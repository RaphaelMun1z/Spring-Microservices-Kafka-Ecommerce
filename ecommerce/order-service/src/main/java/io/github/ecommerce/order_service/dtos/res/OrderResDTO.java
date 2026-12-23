package io.github.ecommerce.order_service.dtos.res;

import io.github.ecommerce.order_service.enums.OrderStatusEnum;
import io.github.ecommerce.order_service.enums.PaymentMethodEnum;

import java.math.BigDecimal;
import io.github.ecommerce.order_service.entities.AddressSnapshot;
import java.time.Instant;
import java.util.List;

public record OrderResDTO(
    String id,
    List<OrderItemResDTO> items,
    BigDecimal totalAmount,
    PaymentMethodEnum paymentMethod,
    OrderStatusEnum status,
    Instant createdAt,
    Instant updatedAt,
    String customerId,
    String currency,
    Instant creationPublishedAt,
    String failureReason,
    AddressSnapshot shippingAddress,
    AddressSnapshot billingAddress,
    io.github.ecommerce.order_service.entities.PricingSnapshot pricing
) {
}
