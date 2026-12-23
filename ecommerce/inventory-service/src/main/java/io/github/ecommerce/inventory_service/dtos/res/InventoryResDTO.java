package io.github.ecommerce.inventory_service.dtos.res;

import io.github.ecommerce.inventory_service.entities.Reservation;
import java.time.Instant;
import java.util.List;

public record InventoryResDTO(
    String id,
    String orderId,
    List<InventoryItemResDTO> items,
    Instant reservedAt,
    Reservation.Status status
) {
}