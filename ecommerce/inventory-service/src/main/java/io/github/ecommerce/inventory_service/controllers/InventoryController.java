package io.github.ecommerce.inventory_service.controllers;

import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/inventory")
public class InventoryController {

    @GetMapping("/instance")
    public String getInstance() {
        return System.getenv()
            .getOrDefault("HOSTNAME", "inventory-local");
    }
}