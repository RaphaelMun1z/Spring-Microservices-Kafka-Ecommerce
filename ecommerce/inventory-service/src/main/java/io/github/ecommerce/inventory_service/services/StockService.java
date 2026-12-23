package io.github.ecommerce.inventory_service.services;

import io.github.ecommerce.inventory_service.entities.Inventory;
import io.github.ecommerce.inventory_service.exceptions.models.BusinessException;
import io.github.ecommerce.inventory_service.exceptions.models.DuplicatedResourceException;
import io.github.ecommerce.inventory_service.exceptions.models.NotFoundException;
import io.github.ecommerce.inventory_service.repositories.InventoryRepository;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import java.util.UUID;

@Service
public class StockService {
    private final InventoryRepository inventory;
    private final JdbcTemplate jdbc;

    public StockService(InventoryRepository inventory, JdbcTemplate jdbc) {
        this.inventory = inventory;
        this.jdbc = jdbc;
    }

    @Transactional(readOnly = true)
    public StockResponse find(String product) {
        var stock = inventory.findById(product).orElseThrow(() -> new NotFoundException("Produto sem estoque cadastrado."));
        return new StockResponse(product, stock.getAvailableQuantity());
    }

    @Transactional(readOnly = true)
    public boolean available(String product) {
        return inventory.findById(product).map(stock -> stock.getAvailableQuantity() > 0).orElse(false);
    }

    @Transactional
    public StockResponse adjust(String product, UUID adjustmentId, int delta) {
        if (product == null || product.isBlank() || product.length() > 100 ||
            adjustmentId == null || delta == 0 || delta == Integer.MIN_VALUE) {
            throw new BusinessException("Dados de ajuste de estoque inválidos.");
        }
        lock("adjustment:" + adjustmentId);
        var previous = jdbc.query("""
            select product_id, delta, resulting_quantity from stock_adjustments where adjustment_id = ?
            """, (rs, row) -> new Adjustment(rs.getString(1), rs.getInt(2), rs.getInt(3)), adjustmentId.toString());
        if (!previous.isEmpty()) {
            var adjustment = previous.getFirst();
            if (!product.equals(adjustment.product()) || delta != adjustment.delta()) {
                throw new DuplicatedResourceException("Identificador de ajuste já usado com outros dados.");
            }
            return new StockResponse(product, adjustment.quantity());
        }
        lock("stock:" + product);
        var existing = inventory.lockByProductId(product);
        Inventory stock;
        if (existing.isEmpty()) {
            if (delta < 0) {
                throw new BusinessException("Produto sem estoque cadastrado.");
            }
            stock = inventory.saveAndFlush(new Inventory(product, delta));
        } else {
            stock = existing.get();
            if (delta > 0) {
                Long reserved = jdbc.queryForObject("""
                    select coalesce(sum(i.quantity), 0)
                    from reservation_items i join reservations r on r.id = i.reservation_id
                    where i.product_id = ? and r.status = 'RESERVED'
                    """, Long.class, product);
                if ((long) stock.getAvailableQuantity() + reserved + delta > Integer.MAX_VALUE) {
                    throw new BusinessException("Ajuste excede o limite de estoque incluindo reservas abertas.");
                }
                stock.release(delta);
            } else {
                stock.reserve(-delta);
            }
        }
        jdbc.update("""
            insert into stock_adjustments(adjustment_id, product_id, delta, resulting_quantity) values (?, ?, ?, ?)
            """, adjustmentId.toString(), product, delta, stock.getAvailableQuantity());
        return new StockResponse(product, stock.getAvailableQuantity());
    }

    private void lock(String key) {
        jdbc.query("select pg_advisory_xact_lock(hashtextextended(?, 0))", rs -> null, key);
    }

    public record StockResponse(String productId, int availableQuantity) {}
    private record Adjustment(String product, int delta, int quantity) {}
}
