package io.github.ecommerce.inventory_service.entities;

public record StockAllocation(String productId, String locationId, int quantity) {}
