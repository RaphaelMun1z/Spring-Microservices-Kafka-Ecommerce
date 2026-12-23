package io.github.ecommerce.inventory_service.dtos.req;

import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;
import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.NotNull;

import java.util.List;

public record ReserveInventoryReqDTO(
    @NotBlank(message = "O identificador do pedido é obrigatório.")
    @Size(max = 100)
    String orderId,

    @NotEmpty(message = "A reserva deve possuir pelo menos um item.")
    @Size(max = 100)
    List<@NotNull @Valid InventoryItemReqDTO> items
) {
}