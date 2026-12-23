package io.github.ecommerce.order_service.entities;

import java.math.BigDecimal;
import java.util.List;

public record PricingSnapshot(BigDecimal subtotal, BigDecimal discountAmount, BigDecimal shippingAmount,
                              BigDecimal shippingDiscount, BigDecimal totalAmount, String couponCode,
                              List<AppliedDiscount> discounts) {
    public PricingSnapshot {
        discounts = List.copyOf(discounts);
    }

    public record AppliedDiscount(String ruleId, String name, String couponCode, DiscountRule.Kind kind,
                                  BigDecimal ruleValue, BigDecimal amount, List<LineDiscount> lines) {
        public AppliedDiscount {
            lines = List.copyOf(lines);
        }
    }

    public record LineDiscount(int itemPosition, BigDecimal amount) {}

    public static PricingSnapshot regular(List<OrderItem> items) {
        BigDecimal subtotal = items.stream().map(OrderItem::getSubtotal)
            .reduce(new BigDecimal("0.00"), BigDecimal::add);
        return new PricingSnapshot(subtotal, new BigDecimal("0.00"), null,
            new BigDecimal("0.00"), subtotal, null, List.of());
    }
}
