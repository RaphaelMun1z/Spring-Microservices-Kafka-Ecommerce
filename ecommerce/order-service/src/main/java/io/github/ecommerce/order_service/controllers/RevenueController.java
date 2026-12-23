package io.github.ecommerce.order_service.controllers;

import io.github.ecommerce.order_service.dtos.res.MeiRevenueReport;
import io.github.ecommerce.order_service.entities.RevenueEntry;
import io.github.ecommerce.order_service.services.RevenueService;
import java.time.LocalDate;
import java.util.UUID;
import org.springframework.data.web.PagedModel;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/api/orders/admin/revenue")
public class RevenueController {
    private final RevenueService revenue;

    public RevenueController(RevenueService revenue) {
        this.revenue = revenue;
    }

    @PutMapping("/entries/{id}")
    public RevenueEntry register(@PathVariable UUID id, @RequestBody RevenueEntry.Request request) {
        return revenue.register(id, request);
    }

    @GetMapping("/entries")
    public PagedModel<RevenueEntry> entries(@RequestParam int year, @RequestParam(defaultValue = "0") int page,
                                            @RequestParam(defaultValue = "20") int size) {
        return new PagedModel<>(revenue.entries(year, page, size));
    }

    @GetMapping("/mei-report")
    public MeiRevenueReport report(@RequestParam int year, @RequestParam LocalDate openedOn) {
        return revenue.report(year, openedOn);
    }
}
