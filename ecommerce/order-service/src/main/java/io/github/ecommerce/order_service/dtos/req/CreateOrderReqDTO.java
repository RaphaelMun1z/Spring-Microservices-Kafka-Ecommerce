package io.github.ecommerce.order_service.dtos.req;

import io.github.ecommerce.order_service.enums.PaymentMethodEnum;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

import java.util.List;
import java.math.BigDecimal;
import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.Digits;
import java.util.UUID;

public record CreateOrderReqDTO(
    @NotEmpty(message = "O pedido deve possuir pelo menos um item.")
    @Size(max = 100)
    List<@NotNull @Valid OrderItemReqDTO> items,

    @NotNull(message = "O método de pagamento é obrigatório.")
    PaymentMethodEnum paymentMethod,

    @Size(min = 1, max = 100)
    String customerId,
    UUID shippingAddressId,
    UUID billingAddressId,
    @Size(max = 40) String couponCode,
    @DecimalMin("0.00") @Digits(integer = 12, fraction = 2) BigDecimal expectedTotal
) {
    public CreateOrderReqDTO(List<OrderItemReqDTO> items, PaymentMethodEnum paymentMethod, String customerId) {
        this(items, paymentMethod, customerId, null, null, null, null);
    }

    public CreateOrderReqDTO(List<OrderItemReqDTO> items, PaymentMethodEnum paymentMethod, String customerId,
                             UUID shippingAddressId, UUID billingAddressId) {
        this(items, paymentMethod, customerId, shippingAddressId, billingAddressId, null, null);
    }
}