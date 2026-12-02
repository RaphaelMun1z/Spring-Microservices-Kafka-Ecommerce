package io.github.ecommerce.inventory_service.dtos.res;

public record InventoryItemResDTO(
    String productId,
    Integer reservedQuantity
) {
}