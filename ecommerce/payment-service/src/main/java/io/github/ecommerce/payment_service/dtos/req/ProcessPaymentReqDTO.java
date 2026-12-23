package io.github.ecommerce.payment_service.dtos.req;

import io.github.ecommerce.payment_service.enums.PaymentMethodEnum;
import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.Digits;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;
import jakarta.validation.constraints.NotNull;

import java.math.BigDecimal;

public record ProcessPaymentReqDTO(
    @NotBlank(message = "O identificador do pedido é obrigatório.")
    @Size(max = 100)
    String orderId,

    @NotNull(message = "O valor do pagamento é obrigatório.")
    @DecimalMin(
        value = "0.01",
        message = "O valor do pagamento deve ser positivo."
    )
    @Digits(
        integer = 12,
        fraction = 2,
        message = "O valor do pagamento possui formato inválido."
    )
    BigDecimal amount,

    @NotNull(message = "O método de pagamento é obrigatório.")
    PaymentMethodEnum method
) {
}