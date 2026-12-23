package io.github.ecommerce.inventory_service.controllers;

import io.github.ecommerce.inventory_service.services.StockLocations;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;
import java.util.List;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/api/inventory/locations")
public class StockLocationController {
    private final StockLocations locations;

    public StockLocationController(StockLocations locations) {
        this.locations = locations;
    }

    @GetMapping
    public List<StockLocations.Location> list(@RequestParam(defaultValue = "0") int page,
        @RequestParam(defaultValue = "20") int size) {
        return locations.list(page, size);
    }

    @PutMapping("/{id}")
    public StockLocations.Location save(@PathVariable String id, @Valid @RequestBody LocationRequest request) {
        return locations.save(id, request.name());
    }

    public record LocationRequest(@NotBlank @Size(max = 160) String name) {}
}
