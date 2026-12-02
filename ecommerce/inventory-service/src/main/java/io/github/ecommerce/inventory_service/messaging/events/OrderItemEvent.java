package io.github.ecommerce.inventory_service.messaging.events;

public record OrderItemEvent(
    String productId,
    Integer quantity
) {
}