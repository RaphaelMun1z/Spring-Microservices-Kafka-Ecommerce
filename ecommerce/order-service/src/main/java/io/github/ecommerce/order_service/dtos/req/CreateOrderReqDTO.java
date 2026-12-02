package io.github.ecommerce.order_service.dtos.req;

import io.github.ecommerce.order_service.enums.PaymentMethodEnum;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.NotNull;

import java.util.List;

public record CreateOrderReqDTO(
    @NotEmpty(message = "O pedido deve possuir pelo menos um item.")
    List<@NotNull @Valid OrderItemReqDTO> items,

    @NotNull(message = "O método de pagamento é obrigatório.")
    PaymentMethodEnum paymentMethod
) {
}