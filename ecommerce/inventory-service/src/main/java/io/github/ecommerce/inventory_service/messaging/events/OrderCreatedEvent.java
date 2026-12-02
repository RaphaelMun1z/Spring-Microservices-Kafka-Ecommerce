package io.github.ecommerce.inventory_service.messaging.events;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;

public record OrderCreatedEvent(
    String eventId,
    String orderId,
    List<OrderItemEvent> items,
    BigDecimal totalAmount,
    String paymentMethod,
    Instant createdAt
) {
}