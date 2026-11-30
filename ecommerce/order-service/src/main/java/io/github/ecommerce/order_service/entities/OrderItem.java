package io.github.ecommerce.order_service.entities;

import java.math.BigDecimal;
import java.util.UUID;

public class OrderItem {
    private final String id;
    private final String productId;
    private final Integer quantity;
    private final BigDecimal unitPrice;

    public OrderItem(String productId, Integer quantity, BigDecimal unitPrice) {
        this.id = UUID.randomUUID().toString();
        this.productId = productId;
        this.quantity = quantity;
        this.unitPrice = unitPrice;
    }

    public String getId() {
        return id;
    }

    public String getProductId() {
        return productId;
    }

    public Integer getQuantity() {
        return quantity;
    }

    public BigDecimal getUnitPrice() {
        return unitPrice;
    }

    public BigDecimal getSubtotal() {
        return unitPrice.multiply(BigDecimal.valueOf(quantity));
    }
}
