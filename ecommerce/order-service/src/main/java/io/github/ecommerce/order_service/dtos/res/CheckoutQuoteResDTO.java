package io.github.ecommerce.order_service.dtos.res;

import io.github.ecommerce.order_service.entities.PricingSnapshot;
import io.github.ecommerce.order_service.entities.SkuSnapshot;
import java.math.BigDecimal;
import java.util.List;

public record CheckoutQuoteResDTO(List<Line> items, PricingSnapshot pricing, String currency) {
    public record Line(String productId, String productName, int quantity, BigDecimal unitPrice,
                       BigDecimal subtotal, SkuSnapshot sku) {}
}
