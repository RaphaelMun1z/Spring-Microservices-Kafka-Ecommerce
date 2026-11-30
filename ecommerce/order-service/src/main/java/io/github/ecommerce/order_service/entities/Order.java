package io.github.ecommerce.order_service.entities;

import io.github.ecommerce.order_service.enums.OrderStatusEnum;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;
import java.util.UUID;

public class Order {
    private final String id;
    private final List<OrderItem> items;
    private OrderStatusEnum status;
    private final Instant createdAt;
    private Instant updatedAt;

    public Order(List<OrderItem> items) {
        this.id = UUID.randomUUID().toString();
        this.items = List.copyOf(items);
        this.status = OrderStatusEnum.CREATED;
        this.createdAt = Instant.now();
        this.updatedAt = this.createdAt;
    }

    public String getId() {
        return id;
    }

    public List<OrderItem> getItems() {
        return items;
    }

    public BigDecimal getTotalAmount() {
        return items.stream()
            .map(OrderItem::getSubtotal)
            .reduce(BigDecimal.ZERO, BigDecimal::add);
    }

    public OrderStatusEnum getStatus() {
        return status;
    }

    public Instant getCreatedAt() {
        return createdAt;
    }

    public Instant getUpdatedAt() {
        return updatedAt;
    }

    public void updateStatus(OrderStatusEnum status) {
        this.status = status;
        this.updatedAt = Instant.now();
    }
}
