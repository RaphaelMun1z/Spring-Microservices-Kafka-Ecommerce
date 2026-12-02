package io.github.ecommerce.inventory_service.messaging.events;

import java.math.BigDecimal;
import java.time.Instant;

public record InventoryReservedEvent(
    String eventId,
    String orderId,
    String reservationId,
    BigDecimal totalAmount,
    String paymentMethod,
    Instant reservedAt
) {
}
