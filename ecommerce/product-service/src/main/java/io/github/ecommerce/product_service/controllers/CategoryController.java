package io.github.ecommerce.product_service.controllers;

import io.github.ecommerce.product_service.entities.CatalogCategory;
import io.github.ecommerce.product_service.services.CatalogService;
import jakarta.validation.Valid;
import jakarta.validation.constraints.*;
import org.springframework.data.web.PagedModel;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/api/categories")
public class CategoryController {
    private final CatalogService catalog;

    public CategoryController(CatalogService catalog) {
        this.catalog = catalog;
    }

    @GetMapping
    public PagedModel<CategoryResponse> list(@RequestParam(defaultValue = "0") int page,
            @RequestParam(defaultValue = "20") int size) {
        return new PagedModel<>(catalog.categories(page, size).map(CategoryResponse::from));
    }

    @PutMapping("/{id}")
    public CategoryResponse put(@PathVariable String id, @Valid @RequestBody CategoryRequest request) {
        return CategoryResponse.from(catalog.saveCategory(id, request.name()));
    }

    public record CategoryRequest(@NotBlank @Size(max = 160) String name) {}
    public record CategoryResponse(String id, String name) {
        static CategoryResponse from(CatalogCategory category) {
            return new CategoryResponse(category.getId(), category.getName());
        }
    }
}
