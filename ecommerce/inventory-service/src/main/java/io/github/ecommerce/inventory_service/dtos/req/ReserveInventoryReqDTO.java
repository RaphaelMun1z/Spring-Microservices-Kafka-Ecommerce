package io.github.ecommerce.inventory_service.dtos.req;

import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.NotNull;

import java.util.List;

public record ReserveInventoryReqDTO(
    @NotBlank(message = "O identificador do pedido é obrigatório.")
    String orderId,

    @NotEmpty(message = "A reserva deve possuir pelo menos um item.")
    List<@NotNull @Valid InventoryItemReqDTO> items
) {
}