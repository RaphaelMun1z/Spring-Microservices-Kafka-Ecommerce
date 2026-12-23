package io.github.ecommerce.order_service.entities;

import io.github.ecommerce.order_service.exceptions.models.BusinessException;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.UUID;

public record RevenueEntry(UUID id, Request data, String actor, Instant recordedAt) {
    public enum Source { ECOMMERCE, EXTERNAL }
    public enum Activity { TRADE, INDUSTRY, SERVICE }

    public record Request(String sourceReference, Source source, String orderId, Activity activity,
                          LocalDate recognizedOn, BigDecimal amount, Boolean fiscalDocument,
                          UUID reversesEntryId) {
        public Request {
            if (sourceReference == null || sourceReference.isBlank() || sourceReference.length() > 160 ||
                source == null || activity == null || recognizedOn == null || amount == null ||
                fiscalDocument == null || amount.signum() <= 0 || amount.compareTo(new BigDecimal("999999999999.99")) > 0 ||
                recognizedOn.isAfter(LocalDate.now(ZoneId.of("America/Sao_Paulo"))) ||
                (source == Source.ECOMMERCE && (orderId == null || orderId.isBlank() || orderId.length() > 36)) ||
                (source == Source.EXTERNAL && orderId != null)) {
                throw new BusinessException("Registro de receita inválido.");
            }
            sourceReference = sourceReference.strip();
            try {
                amount = amount.setScale(2, RoundingMode.UNNECESSARY);
            } catch (ArithmeticException e) {
                throw new BusinessException("Receita deve ter até duas casas decimais.");
            }
        }
    }
}
