package io.github.ecommerce.order_service.entities;

import jakarta.persistence.*;
import io.github.ecommerce.order_service.exceptions.models.BusinessException;

import java.math.BigDecimal;
import java.util.UUID;
import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.type.SqlTypes;

@Entity
@Table(name = "order_items")
public class OrderItem {
    @Id
    @Column(length = 36)
    private String id;
    @Column(nullable = false, length = 100)
    private String productId;
    @Column(length = 160)
    private String productName;
    @Column(nullable = false)
    private Integer quantity;
    @Column(nullable = false, precision = 14, scale = 2)
    private BigDecimal unitPrice;
    @JdbcTypeCode(SqlTypes.JSON)
    @Column(name = "sku_snapshot", columnDefinition = "jsonb")
    private SkuSnapshot sku;

    protected OrderItem() {}

    public OrderItem(String productId, Integer quantity, BigDecimal unitPrice) {
        this(productId, null, quantity, unitPrice);
    }

    public OrderItem(String productId, String productName, Integer quantity, BigDecimal unitPrice) {
        this(productId, productName, quantity, unitPrice, null);
    }

    public OrderItem(String productId, String productName, Integer quantity, BigDecimal unitPrice, SkuSnapshot sku) {
        if (productId == null || productId.isBlank() || productId.length() > 100 || quantity == null || quantity <= 0) {
            throw new BusinessException("Item do pedido inválido.");
        }
        if (productName != null && (productName.isBlank() || productName.length() > 160)) {
            throw new BusinessException("Nome do produto inválido.");
        }
        this.id = UUID.randomUUID().toString();
        this.productId = productId;
        this.productName = productName;
        this.quantity = quantity;
        this.unitPrice = validatePrice(unitPrice);
        this.sku = sku;
    }

    public static BigDecimal validatePrice(BigDecimal unitPrice) {
        if (unitPrice == null || unitPrice.signum() <= 0 ||
            unitPrice.compareTo(new BigDecimal("999999999999.99")) > 0) {
            throw new BusinessException("Preço inválido.");
        }
        try {
            return unitPrice.setScale(2, java.math.RoundingMode.UNNECESSARY);
        } catch (ArithmeticException e) {
            throw new BusinessException("Preço deve ter até duas casas decimais.");
        }
    }

    public String getId() {
        return id;
    }

    public String getProductId() {
        return productId;
    }

    public String getProductName() { return productName; }
    public SkuSnapshot getSku() { return sku; }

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
