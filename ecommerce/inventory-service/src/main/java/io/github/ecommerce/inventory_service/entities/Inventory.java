package io.github.ecommerce.inventory_service.entities;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import io.github.ecommerce.inventory_service.exceptions.models.BusinessException;

@Entity
@Table(name = "inventory")
public class Inventory {
    @Id
    @Column(length = 100)
    private String productId;

    @Column(nullable = false)
    private int availableQuantity;

    protected Inventory() {}

    public Inventory(String productId, int availableQuantity) {
        if (productId == null || productId.isBlank() || productId.length() > 100 || availableQuantity < 0) {
            throw new BusinessException("Estoque inicial inválido.");
        }
        this.productId = productId;
        this.availableQuantity = availableQuantity;
    }

    public String getProductId() { return productId; }
    public int getAvailableQuantity() { return availableQuantity; }

    public void reserve(int quantity) {
        if (quantity <= 0 || quantity > availableQuantity) {
            throw new BusinessException("Quantidade solicitada indisponível em estoque.");
        }
        availableQuantity -= quantity;
    }

    public void release(int quantity) {
        if (quantity <= 0) {
            throw new BusinessException("Quantidade inválida.");
        }
        try {
            availableQuantity = Math.addExact(availableQuantity, quantity);
        } catch (ArithmeticException e) {
            throw new BusinessException("Quantidade total excede o limite de estoque.");
        }
    }
}
