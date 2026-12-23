package io.github.ecommerce.product_service.controllers;

import io.github.ecommerce.product_service.services.CatalogService;
import java.math.BigDecimal;
import java.util.List;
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
            .map(p -> new Quote(p.getProductId(), p.getName(), p.getUnitPrice(), "BRL")).toList();
    }

    public record Quote(String id, String name, BigDecimal unitPrice, String currency) {}
}
