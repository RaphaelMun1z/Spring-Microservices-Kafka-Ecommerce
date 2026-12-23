package io.github.ecommerce.inventory_service.controllers;

import io.github.ecommerce.inventory_service.services.StockService;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/api/inventory/availability")
public class AvailabilityController {
    private final StockService stocks;

    public AvailabilityController(StockService stocks) {
        this.stocks = stocks;
    }

    @GetMapping("/{product}")
    public AvailabilityResponse availability(@PathVariable String product) {
        return new AvailabilityResponse(product, stocks.available(product));
    }

    public record AvailabilityResponse(String productId, boolean inStock) {}
}
