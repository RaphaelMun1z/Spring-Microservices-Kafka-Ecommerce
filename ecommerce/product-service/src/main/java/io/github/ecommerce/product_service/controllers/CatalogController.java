package io.github.ecommerce.product_service.controllers;

import io.github.ecommerce.product_service.entities.CatalogPrice;
import io.github.ecommerce.product_service.entities.SkuDetails;
import io.github.ecommerce.product_service.services.CatalogService;
import jakarta.validation.Valid;
import jakarta.validation.constraints.*;
import org.springframework.data.web.PagedModel;
import org.springframework.web.bind.annotation.*;
import java.math.BigDecimal;
import java.util.List;

@RestController
@RequestMapping("/api/products")
public class CatalogController {
    private final CatalogService catalog;

    public CatalogController(CatalogService catalog) {
        this.catalog = catalog;
    }

    @GetMapping
    public PagedModel<ProductResponse> list(@RequestParam(defaultValue = "") String search,
        @RequestParam(defaultValue = "0") int page, @RequestParam(defaultValue = "20") int size,
        @RequestParam(required = false) String categoryId) {
        return new PagedModel<>(catalog.list(search, page, size, false, categoryId).map(ProductResponse::from));
    }

    @GetMapping("/admin/list")
    public PagedModel<ProductResponse> listAll(@RequestParam(defaultValue = "") String search,
        @RequestParam(defaultValue = "0") int page, @RequestParam(defaultValue = "20") int size,
        @RequestParam(required = false) String categoryId) {
        return new PagedModel<>(catalog.list(search, page, size, true, categoryId).map(ProductResponse::from));
    }

    @GetMapping("/{id}")
    public ProductResponse get(@PathVariable String id) {
        return ProductResponse.from(catalog.findActive(id));
    }

    @PutMapping("/{id}")
    public ProductResponse put(@PathVariable String id, @Valid @RequestBody ProductRequest request) {
        return ProductResponse.from(catalog.save(id, request.name(), request.description(), request.unitPrice(), request.active(), request.sku()));
    }

    @PostMapping("/{id}/deactivate")
    public ProductResponse deactivate(@PathVariable String id) {
        return ProductResponse.from(catalog.deactivate(id));
    }

    @PutMapping("/{id}/category")
    public ProductResponse category(@PathVariable String id, @Valid @RequestBody CategoryAssignment request) {
        return ProductResponse.from(catalog.assignCategory(id, request.categoryId()));
    }

    @PutMapping("/{id}/categories")
    public ProductResponse categories(@PathVariable String id, @Valid @RequestBody CategoriesAssignment request) {
        return ProductResponse.from(catalog.assignCategories(id, request.categoryIds()));
    }

    public record CategoryAssignment(@Size(max = 100) String categoryId) {}
    public record CategoriesAssignment(@NotNull @Size(max = 50) List<@NotBlank @Size(max = 100) String> categoryIds) {}

    public record ProductRequest(
        @NotBlank @Size(max = 160) String name,
        @Size(max = 2000) String description,
        @NotNull @DecimalMin("0.01") @Digits(integer = 12, fraction = 2) BigDecimal unitPrice,
        @NotNull Boolean active,
        SkuDetails sku
    ) {}

    public record ProductResponse(String id, String name, String description, BigDecimal unitPrice, String currency,
        boolean active, String categoryId, List<String> categoryIds, SkuDetails sku) {
        static ProductResponse from(CatalogPrice product) {
            return new ProductResponse(product.getProductId(), product.getName(), product.getDescription(),
                product.getUnitPrice(), "BRL", product.isActive(), product.getCategoryId(), product.getCategoryIds(), product.getSku());
        }
    }
}
