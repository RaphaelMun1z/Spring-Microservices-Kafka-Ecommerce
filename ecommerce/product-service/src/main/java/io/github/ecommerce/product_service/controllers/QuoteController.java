package io.github.ecommerce.product_service.controllers;

import io.github.ecommerce.product_service.services.CatalogService;
import java.math.BigDecimal;
import java.util.List;
import java.util.Map;
import io.github.ecommerce.product_service.entities.SkuDetails;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/internal/catalog")
public class QuoteController {
    private final CatalogService catalog;

    public QuoteController(CatalogService catalog) {
        this.catalog = catalog;
    }

    @PostMapping("/quote")
    public List<Quote> quote(@RequestBody List<String> ids) {
        return catalog.quote(ids).stream()
            .map(p -> new Quote(p.getProductId(), p.getName(), p.getUnitPrice(), "BRL", SkuQuote.from(p.getSku()))).toList();
    }

    public record Quote(String id, String name, BigDecimal unitPrice, String currency, SkuQuote sku) {}

    public record SkuQuote(String familyId, String brand, Integer weightGrams, Integer lengthMm, Integer widthMm,
        Integer heightMm, String ncm, String gtin, Map<String, String> attributes) {
        static SkuQuote from(SkuDetails details) {
            return new SkuQuote(details.familyId(), details.brand(), details.weightGrams(), details.lengthMm(),
                details.widthMm(), details.heightMm(), details.ncm(), details.gtin(), details.attributes());
        }
    }
}
