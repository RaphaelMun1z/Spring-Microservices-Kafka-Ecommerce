package io.github.ecommerce.order_service.controllers;

import io.github.ecommerce.order_service.entities.DiscountRule;
import io.github.ecommerce.order_service.services.PricingService;
import org.springframework.data.web.PagedModel;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/api/orders/admin/discounts")
public class DiscountController {
    private final PricingService pricing;

    public DiscountController(PricingService pricing) {
        this.pricing = pricing;
    }

    @PostMapping
    @ResponseStatus(HttpStatus.CREATED)
    public DiscountRule create(@RequestBody DiscountRule.Definition definition) {
        return pricing.create(definition);
    }

    @PutMapping("/{id}")
    public DiscountRule update(@PathVariable String id, @RequestBody DiscountRule.Definition definition) {
        return pricing.update(id, definition);
    }

    @GetMapping
    public PagedModel<DiscountRule> list(@RequestParam(defaultValue = "0") int page,
                                         @RequestParam(defaultValue = "20") int size) {
        return new PagedModel<>(pricing.list(page, size));
    }

    @PostMapping("/{id}/deactivate")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void deactivate(@PathVariable String id) {
        pricing.deactivate(id);
    }
}
