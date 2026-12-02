package io.github.ecommerce.inventory_service.entities;

public class Inventory {
    private final Product product;
    private final Integer availableQuantity;

    public Inventory(Product product, Integer availableQuantity) {
        this.product = product;
        this.availableQuantity = availableQuantity;
    }

    public Product getProduct() {
        return product;
    }

    public Integer getAvailableQuantity() {
        return availableQuantity;
    }

    public boolean hasAvailableQuantity(Integer quantity) {
        return quantity != null
            && quantity > 0
            && availableQuantity >= quantity;
    }
}