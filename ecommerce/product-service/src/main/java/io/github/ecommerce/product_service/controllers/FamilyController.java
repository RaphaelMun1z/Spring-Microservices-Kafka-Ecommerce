package io.github.ecommerce.product_service.controllers;

import io.github.ecommerce.product_service.entities.CatalogFamily;
import io.github.ecommerce.product_service.services.CatalogService;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;
import org.springframework.data.web.PagedModel;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/api/product-families")
public class FamilyController {
    private final CatalogService catalog;

    public FamilyController(CatalogService catalog) {
        this.catalog = catalog;
    }

    @GetMapping
    public PagedModel<FamilyResponse> list(@RequestParam(defaultValue = "0") int page,
        @RequestParam(defaultValue = "20") int size) {
        return new PagedModel<>(catalog.families(page, size, false).map(FamilyResponse::from));
    }

    @GetMapping("/admin/list")
    public PagedModel<FamilyResponse> listAll(@RequestParam(defaultValue = "0") int page,
        @RequestParam(defaultValue = "20") int size) {
        return new PagedModel<>(catalog.families(page, size, true).map(FamilyResponse::from));
    }

    @GetMapping("/{id}")
    public FamilyResponse get(@PathVariable String id) {
        return FamilyResponse.from(catalog.findFamily(id, false));
    }

    @GetMapping("/{id}/variants")
    public PagedModel<CatalogController.ProductResponse> variants(@PathVariable String id,
        @RequestParam(defaultValue = "0") int page, @RequestParam(defaultValue = "20") int size) {
        return new PagedModel<>(catalog.variants(id, page, size, false).map(CatalogController.ProductResponse::from));
    }

    @GetMapping("/admin/{id}/variants")
    public PagedModel<CatalogController.ProductResponse> allVariants(@PathVariable String id,
        @RequestParam(defaultValue = "0") int page, @RequestParam(defaultValue = "20") int size) {
        return new PagedModel<>(catalog.variants(id, page, size, true).map(CatalogController.ProductResponse::from));
    }

    @PutMapping("/{id}")
    public FamilyResponse save(@PathVariable String id, @Valid @RequestBody FamilyRequest request) {
        return FamilyResponse.from(catalog.saveFamily(id, request.name(), request.description()));
    }

    public record FamilyRequest(@NotBlank @Size(max = 160) String name, @Size(max = 2000) String description) {}

    public record FamilyResponse(String id, String name, String description) {
        static FamilyResponse from(CatalogFamily family) {
            return new FamilyResponse(family.getId(), family.getName(), family.getDescription());
        }
    }
}
