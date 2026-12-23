package io.github.ecommerce.order_service.dtos.req;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Positive;

public record OrderItemReqDTO(
    @NotBlank(message = "O identificador do produto é obrigatório.")
    @Size(max = 100)
    String productId,

    @NotNull(message = "A quantidade é obrigatória.")
    @Positive(message = "A quantidade deve ser maior que zero.")
    Integer quantity
) {
}