package io.github.ecommerce.inventory_service.services;

import io.github.ecommerce.inventory_service.dtos.req.InventoryItemReqDTO;
import io.github.ecommerce.inventory_service.dtos.req.ReserveInventoryReqDTO;
import io.github.ecommerce.inventory_service.dtos.res.InventoryItemResDTO;
import io.github.ecommerce.inventory_service.dtos.res.InventoryResDTO;
import io.github.ecommerce.inventory_service.entities.Inventory;
import io.github.ecommerce.inventory_service.entities.Product;
import io.github.ecommerce.inventory_service.exceptions.models.BusinessException;
import io.github.ecommerce.inventory_service.exceptions.models.NotFoundException;
import org.springframework.stereotype.Service;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

@Service
public class InventoryService {
    private static final Map<String, Inventory> INVENTORY = Map.of(
        "PROD-001", new Inventory(
            new Product("PROD-001", "Produto 1", new BigDecimal("150.00")),
            100
        ),
        "PROD-002", new Inventory(
            new Product("PROD-002", "Produto 2", new BigDecimal("200.00")),
            50
        ),
        "PROD-003", new Inventory(
            new Product("PROD-003", "Produto 3", new BigDecimal("350.00")),
            30
        ),
        "PROD-004", new Inventory(
            new Product("PROD-004", "Produto 4", new BigDecimal("89.90")),
            80
        ),
        "PROD-005", new Inventory(
            new Product("PROD-005", "Produto 5", new BigDecimal("49.90")),
            200
        )
    );

    public InventoryResDTO reserveInventory(ReserveInventoryReqDTO request) {
        Map<String, Integer> quantities = groupItems(request.items());

        List<InventoryItemResDTO> items = quantities.entrySet()
            .stream()
            .map(entry -> reserveItem(
                entry.getKey(),
                entry.getValue()
            ))
            .toList();

        return new InventoryResDTO(
            UUID.randomUUID().toString(),
            request.orderId(),
            items,
            Instant.now()
        );
    }

    private Map<String, Integer> groupItems(List<InventoryItemReqDTO> items) {
        Map<String, Integer> quantities = new LinkedHashMap<>();

        for (InventoryItemReqDTO item : items) {
            try {
                quantities.merge(
                    item.productId(),
                    item.quantity(),
                    Math::addExact
                );
            } catch (ArithmeticException exception) {
                throw new BusinessException(
                    "Quantidade total solicitada inválida."
                );
            }
        }

        return quantities;
    }

    private InventoryItemResDTO reserveItem(
        String productId,
        Integer quantity
    ) {
        Inventory inventory = INVENTORY.get(productId);

        if (inventory == null) {
            throw new NotFoundException(
                "Produto não encontrado."
            );
        }

        if (!inventory.hasAvailableQuantity(quantity)) {
            throw new BusinessException(
                "Quantidade solicitada indisponível em estoque."
            );
        }

        return new InventoryItemResDTO(
            productId,
            quantity
        );
    }
}