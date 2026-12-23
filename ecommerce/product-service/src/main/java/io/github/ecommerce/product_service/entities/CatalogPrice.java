package io.github.ecommerce.product_service.entities;

import jakarta.persistence.*;
import io.github.ecommerce.product_service.exceptions.models.BusinessException;
import java.math.RoundingMode;
import java.math.BigDecimal;

@Entity
@Table(name = "catalog_prices")
public class CatalogPrice {
    @Id
    @Column(length = 100)
    private String productId;

    @Column(nullable = false, precision = 14, scale = 2)
    private BigDecimal unitPrice;

    @Column(nullable = false, length = 160)
    private String name;

    @Column(length = 2000)
    private String description;

    @Column(nullable = false)
    private boolean active;

    @Column(length = 100)
    private String categoryId;

    protected CatalogPrice() {}

    public String getCategoryId() { return categoryId; }
    public void assignCategory(String categoryId) { this.categoryId = categoryId; }

    public CatalogPrice(String productId, BigDecimal unitPrice) {
        if (productId == null || productId.isBlank() || productId.length() > 100) {
            throw new BusinessException("Identificador do produto inválido.");
        }
        this.productId = productId;
        update(productId, null, unitPrice, true);
    }

    public void update(String name, String description, BigDecimal price, boolean active) {
        if (name == null || name.isBlank() || name.length() > 160 ||
            (description != null && description.length() > 2000)) {
            throw new BusinessException("Dados de produto inválidos.");
        }
        this.unitPrice = validatePrice(price);
        this.name = name.strip();
        this.description = description;
        this.active = active;
    }

    static BigDecimal validatePrice(BigDecimal amount) {
        if (amount == null || amount.signum() <= 0 ||
            amount.compareTo(new BigDecimal("999999999999.99")) > 0) {
            throw new BusinessException("Preço inválido.");
        }
        try {
            return amount.setScale(2, RoundingMode.UNNECESSARY);
        } catch (ArithmeticException e) {
            throw new BusinessException("Preço deve ter até duas casas decimais.");
        }
    }

    public BigDecimal getUnitPrice() { return unitPrice; }
    public String getProductId() { return productId; }
    public String getName() { return name; }
    public String getDescription() { return description; }
    public void deactivate() { active = false; }
    public boolean isActive() { return active; }
}
