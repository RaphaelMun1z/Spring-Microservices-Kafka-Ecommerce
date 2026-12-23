package io.github.ecommerce.order_service.entities;

import io.github.ecommerce.order_service.exceptions.models.BusinessException;
import java.util.Map;

public record SkuSnapshot(String familyId, String brand, Integer weightGrams, Integer lengthMm, Integer widthMm,
    Integer heightMm, String ncm, String gtin, Map<String, String> attributes) {

    public SkuSnapshot {
        if (invalidText(familyId, 100) || invalidText(brand, 160) || invalidMeasure(weightGrams) ||
            invalidMeasure(lengthMm) || invalidMeasure(widthMm) || invalidMeasure(heightMm) ||
            (ncm != null && (!ncm.matches("[0-9]{8}") || ncm.equals("00000000"))) ||
            (gtin != null && !gtin.matches("[0-9]{8}|[0-9]{12}|[0-9]{13}|[0-9]{14}"))) {
            throw new BusinessException("Dados de SKU inválidos.");
        }
        if (attributes == null) attributes = Map.of();
        if (attributes.size() > 40 || attributes.entrySet().stream().anyMatch(entry ->
            entry.getKey() == null || invalidText(entry.getKey(), 80) ||
            entry.getValue() == null || invalidText(entry.getValue(), 160))) {
            throw new BusinessException("Atributos de SKU inválidos.");
        }
        attributes = Map.copyOf(attributes);
    }

    private static boolean invalidText(String value, int maxLength) {
        return value != null && (value.isBlank() || value.length() > maxLength);
    }

    private static boolean invalidMeasure(Integer value) {
        return value != null && value <= 0;
    }
}
