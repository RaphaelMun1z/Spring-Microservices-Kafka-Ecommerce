package io.github.ecommerce.product_service.entities;

import io.github.ecommerce.product_service.exceptions.models.BusinessException;
import java.net.URI;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

public record SkuDetails(String familyId, String brand, Integer weightGrams, Integer lengthMm, Integer widthMm,
    Integer heightMm, String ncm, String gtin, Map<String, String> attributes, List<String> imageUrls) {

    public SkuDetails {
        if (familyId != null && (familyId.isBlank() || familyId.length() > 100)) {
            throw new BusinessException("Família do SKU inválida.");
        }
        if (brand != null) {
            brand = brand.strip();
            if (brand.isEmpty() || brand.length() > 160) throw new BusinessException("Marca inválida.");
        }
        if (invalidMeasure(weightGrams) || invalidMeasure(lengthMm) || invalidMeasure(widthMm) || invalidMeasure(heightMm)) {
            throw new BusinessException("Peso e dimensões devem ser positivos.");
        }
        if (ncm != null && (!ncm.matches("[0-9]{8}") || ncm.equals("00000000"))) {
            throw new BusinessException("Informe um NCM de oito dígitos.");
        }
        if (gtin != null && !gtin.matches("[0-9]{8}|[0-9]{12}|[0-9]{13}|[0-9]{14}")) {
            throw new BusinessException("GTIN inválido.");
        }
        attributes = normalizeAttributes(attributes);
        imageUrls = validateImages(imageUrls);
    }

    private static boolean invalidMeasure(Integer value) {
        return value != null && value <= 0;
    }

    private static Map<String, String> normalizeAttributes(Map<String, String> attributes) {
        if (attributes == null) return Map.of();
        if (attributes.size() > 40) throw new BusinessException("Informe até 40 atributos por SKU.");
        var normalized = new LinkedHashMap<String, String>();
        attributes.forEach((key, value) -> {
            if (key == null || key.isBlank() || key.length() > 80 || value == null || value.isBlank() || value.length() > 160) {
                throw new BusinessException("Atributo do SKU inválido.");
            }
            String name = key.strip().toLowerCase(Locale.ROOT);
            if (normalized.putIfAbsent(name, value.strip()) != null) {
                throw new BusinessException("Atributo do SKU duplicado.");
            }
        });
        return Map.copyOf(normalized);
    }

    private static List<String> validateImages(List<String> images) {
        if (images == null) return List.of();
        if (images.size() > 10) throw new BusinessException("Informe até dez imagens por SKU.");
        var validated = new ArrayList<String>();
        for (String image : images) {
            if (image == null || image.length() > 2048) throw new BusinessException("URL de imagem inválida.");
            try {
                URI uri = URI.create(image);
                if (!("https".equalsIgnoreCase(uri.getScheme()) || "http".equalsIgnoreCase(uri.getScheme())) ||
                    uri.getHost() == null || uri.getUserInfo() != null) {
                    throw new BusinessException("URL de imagem inválida.");
                }
            } catch (IllegalArgumentException e) {
                throw new BusinessException("URL de imagem inválida.");
            }
            validated.add(image);
        }
        return List.copyOf(validated);
    }
}
