package io.github.ecommerce.order_service.messaging.events;

public record OrderItemEvent(
    String productId,
    Integer quantity
) {
}