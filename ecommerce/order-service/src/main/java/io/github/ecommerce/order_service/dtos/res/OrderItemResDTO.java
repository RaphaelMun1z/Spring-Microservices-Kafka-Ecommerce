package io.github.ecommerce.order_service.dtos.res;

import java.math.BigDecimal;

public record OrderItemResDTO(
    String id,
    String productId,
    Integer quantity,
    BigDecimal unitPrice,
    BigDecimal subtotal,
    String productName
) {
}
