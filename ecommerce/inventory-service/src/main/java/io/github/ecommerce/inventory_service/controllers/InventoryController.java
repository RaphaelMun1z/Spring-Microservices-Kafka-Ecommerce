package io.github.ecommerce.inventory_service.controllers;

import io.github.ecommerce.inventory_service.controllers.contracts.InventoryControllerContract;
import org.springframework.http.MediaType;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/inventory")
public class InventoryController implements InventoryControllerContract {

    @Override
    @GetMapping(
        value = "/instance",
        produces = MediaType.TEXT_PLAIN_VALUE
    )
    public String getInstance() {
        return System.getenv()
            .getOrDefault("HOSTNAME", "inventory-local");
    }
}