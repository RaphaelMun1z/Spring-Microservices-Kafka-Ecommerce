package io.github.ecommerce.inventory_service.controllers;

import io.github.ecommerce.inventory_service.controllers.contracts.InventoryControllerContract;
import io.github.ecommerce.inventory_service.dtos.req.ReserveInventoryReqDTO;
import io.github.ecommerce.inventory_service.dtos.res.InventoryResDTO;
import io.github.ecommerce.inventory_service.services.InventoryService;
import jakarta.validation.Valid;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/api/inventory")
public class InventoryController implements InventoryControllerContract {

    private final InventoryService inventoryService;

    public InventoryController(InventoryService inventoryService) {
        this.inventoryService = inventoryService;
    }

    @Override
    @GetMapping(
        value = "/instance",
        produces = MediaType.TEXT_PLAIN_VALUE
    )
    public String getInstance() {
        return System.getenv()
            .getOrDefault("HOSTNAME", "inventory-local");
    }

    @Override
    @PostMapping(
        value = "/reserve",
        consumes = MediaType.APPLICATION_JSON_VALUE,
        produces = MediaType.APPLICATION_JSON_VALUE
    )
    public ResponseEntity<InventoryResDTO> reserveInventory(
        @Valid @RequestBody ReserveInventoryReqDTO request
    ) {
        InventoryResDTO response =
            inventoryService.reserveInventory(request);

        return ResponseEntity
            .status(HttpStatus.CREATED)
            .body(response);
    }

    @GetMapping("/reservations/{orderId}")
    public InventoryResDTO getReservation(@PathVariable String orderId) {
        return inventoryService.findReservation(orderId);
    }

    @PostMapping("/reservations/{orderId}/confirm")
    public InventoryResDTO confirm(@PathVariable String orderId) {
        return inventoryService.confirm(orderId);
    }

    @PostMapping("/reservations/{orderId}/release")
    public InventoryResDTO release(@PathVariable String orderId) {
        return inventoryService.release(orderId);
    }
}
