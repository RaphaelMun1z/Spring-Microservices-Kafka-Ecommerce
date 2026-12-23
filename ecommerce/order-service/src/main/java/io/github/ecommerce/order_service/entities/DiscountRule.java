package io.github.ecommerce.order_service.entities;

import io.github.ecommerce.order_service.exceptions.models.BusinessException;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.Instant;
import java.util.Locale;

public record DiscountRule(String id, boolean active, Definition definition) {
    public enum Kind { FIXED, PERCENT, FREE_SHIPPING }

    public record Definition(String name, String couponCode, Kind kind, BigDecimal value,
                             String productId, Integer minimumQuantity, BigDecimal minimumSubtotal,
                             Instant startsAt, Instant endsAt, boolean stackable,
                             Integer maxUses, Integer maxUsesPerCustomer) {
        public Definition {
            if (name == null || name.isBlank() || name.length() > 160 || kind == null ||
                startsAt == null || endsAt == null || !endsAt.isAfter(startsAt) ||
                productId != null && (productId.isBlank() || productId.length() > 100)) {
                throw new BusinessException("Regra de desconto invalida.");
            }
            name = name.strip();
            couponCode = normalizeCode(couponCode);
            minimumQuantity = minimumQuantity == null ? 1 : minimumQuantity;
            minimumSubtotal = minimumSubtotal == null ? new BigDecimal("0.00") : monetary(minimumSubtotal);
            if (minimumQuantity < 1 || minimumSubtotal.signum() < 0 ||
                maxUses != null && maxUses < 1 || maxUsesPerCustomer != null && maxUsesPerCustomer < 1) {
                throw new BusinessException("Limites de desconto invalidos.");
            }
            if (kind == Kind.FREE_SHIPPING) {
                if (couponCode == null || value != null) {
                    throw new BusinessException("Frete gratis exige cupom sem valor de desconto fixo.");
                }
            } else {
                if (value == null || value.signum() <= 0) throw new BusinessException("Desconto deve ser positivo.");
                value = monetary(value);
                if (kind == Kind.PERCENT && value.compareTo(BigDecimal.valueOf(100)) > 0) {
                    throw new BusinessException("Desconto percentual excede 100%.");
                }
            }
        }
    }

    public static String normalizeCode(String code) {
        if (code == null) return null;
        String normalized = code.strip().toUpperCase(Locale.ROOT);
        if (!normalized.matches("[A-Z0-9_-]{1,40}")) throw new BusinessException("Codigo de cupom invalido.");
        return normalized;
    }

    private static BigDecimal monetary(BigDecimal value) {
        if (value.abs().compareTo(new BigDecimal("999999999999.99")) > 0) {
            throw new BusinessException("Valor de desconto excede o limite monetario.");
        }
        try {
            return value.setScale(2, RoundingMode.UNNECESSARY);
        } catch (ArithmeticException e) {
            throw new BusinessException("Valor de desconto deve ter ate duas casas decimais.");
        }
    }
}
