package io.github.ecommerce.inventory_service.controllers;

import io.github.ecommerce.inventory_service.services.StockService;
import io.github.ecommerce.inventory_service.services.StockService.StockResponse;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotNull;
import org.springframework.web.bind.annotation.*;
import java.util.UUID;

@RestController
@RequestMapping("/api/inventory/stock")
public class StockController {
    private final StockService stocks;

    public StockController(StockService stocks) {
        this.stocks = stocks;
    }

    @GetMapping("/{product}")
    public StockResponse get(@PathVariable String product) {
        return stocks.find(product);
    }

    @PostMapping("/{product}/adjustments")
    public StockResponse adjust(@PathVariable String product, @Valid @RequestBody AdjustmentRequest request) {
        return stocks.adjust(product, request.adjustmentId(), request.delta());
    }

    public record AdjustmentRequest(@NotNull UUID adjustmentId, @NotNull Integer delta) {}
}
