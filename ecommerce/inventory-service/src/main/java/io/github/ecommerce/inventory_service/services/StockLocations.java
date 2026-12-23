package io.github.ecommerce.inventory_service.services;

import io.github.ecommerce.inventory_service.entities.Inventory;
import io.github.ecommerce.inventory_service.entities.StockAllocation;
import io.github.ecommerce.inventory_service.entities.StockCondition;
import io.github.ecommerce.inventory_service.exceptions.models.BusinessException;
import io.github.ecommerce.inventory_service.exceptions.models.NotFoundException;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import java.util.TreeSet;
import java.util.stream.Collectors;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class StockLocations {
    public static final String DEFAULT_LOCATION = "principal";
    private final JdbcTemplate jdbc;

    public StockLocations(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    @Transactional
    public Location save(String id, String name) {
        if (id == null || id.isBlank() || id.length() > 100 || name == null || name.isBlank() || name.length() > 160) {
            throw new BusinessException("Local de estoque inválido.");
        }
        jdbc.update("""
            insert into stock_locations(id, name) values (?, ?)
            on conflict (id) do update set name = excluded.name
            """, id, name.strip());
        return new Location(id, name.strip());
    }

    @Transactional(readOnly = true)
    public List<Location> list(int page, int size) {
        if (page < 0 || size < 1 || size > 100) throw new BusinessException("Paginação inválida.");
        return jdbc.query("select id, name from stock_locations order by id limit ? offset ?",
            (rs, row) -> new Location(rs.getString(1), rs.getString(2)), size, (long) page * size);
    }

    void requireLocation(String locationId) {
        if (!Boolean.TRUE.equals(jdbc.queryForObject("select exists(select 1 from stock_locations where id = ?)",
            Boolean.class, locationId))) throw new NotFoundException("Local de estoque não encontrado.");
    }

    List<Balance> balances(String productId) {
        return jdbc.query("""
            select location_id, condition, available_quantity from inventory_location_stock
            where product_id = ? order by location_id, condition
            """, (rs, row) -> new Balance(rs.getString(1), StockCondition.valueOf(rs.getString(2)), rs.getInt(3)), productId);
    }

    void adjust(String productId, String locationId, StockCondition condition, int delta) {
        var current = jdbc.query("""
            select available_quantity from inventory_location_stock
            where product_id = ? and location_id = ? and condition = ?
            """, (rs, row) -> rs.getInt(1), productId, locationId, condition.name());
        long next = (current.isEmpty() ? 0L : current.getFirst().longValue()) + delta;
        if (next < 0 || next > Integer.MAX_VALUE) {
            throw new BusinessException("Quantidade inválida no local de estoque selecionado.");
        }
        jdbc.update("""
            insert into inventory_location_stock(product_id, location_id, condition, available_quantity) values (?, ?, ?, ?)
            on conflict (product_id, location_id, condition) do update set available_quantity = excluded.available_quantity
            """, productId, locationId, condition.name(), (int) next);
    }

    // The caller holds the aggregate inventory row locks in product order.
    List<StockAllocation> plan(Map<String, Integer> quantities, Map<String, Inventory> stocks) {
        var balancesByProduct = new TreeMap<String, List<Balance>>();
        TreeSet<String> commonLocations = null;
        for (var item : quantities.entrySet()) {
            var balances = sellableBalances(stocks.get(item.getKey()));
            balancesByProduct.put(item.getKey(), balances);
            var candidates = balances.stream().filter(balance -> balance.availableQuantity() >= item.getValue())
                .map(Balance::locationId).collect(Collectors.toCollection(TreeSet::new));
            if (commonLocations == null) commonLocations = candidates;
            else commonLocations.retainAll(candidates);
        }

        var allocations = new ArrayList<StockAllocation>();
        if (commonLocations != null && !commonLocations.isEmpty()) {
            String location = commonLocations.first();
            quantities.forEach((product, quantity) -> allocations.add(new StockAllocation(product, location, quantity)));
            return allocations;
        }

        for (var item : quantities.entrySet()) {
            int remaining = item.getValue();
            var balances = balancesByProduct.get(item.getKey()).stream()
                .sorted(Comparator.comparingInt(Balance::availableQuantity).reversed().thenComparing(Balance::locationId)).toList();
            for (var balance : balances) {
                if (remaining == 0) break;
                int quantity = Math.min(remaining, balance.availableQuantity());
                if (quantity == 0) continue;
                allocations.add(new StockAllocation(item.getKey(), balance.locationId(), quantity));
                remaining -= quantity;
            }
            if (remaining != 0) throw new BusinessException("Quantidade solicitada indisponível nos locais de estoque.");
        }
        return allocations;
    }

    List<Balance> sellableBalances(Inventory stock) {
        var balances = balances(stock.getProductId()).stream().filter(balance -> balance.condition() == StockCondition.SELLABLE).toList();
        if (balances.stream().mapToLong(Balance::availableQuantity).sum() != stock.getAvailableQuantity()) {
            throw new IllegalStateException("Saldo agregado de estoque diverge dos locais.");
        }
        return balances;
    }

    void reserve(String reservationId, List<StockAllocation> allocations) {
        for (var allocation : allocations) {
            int updated = jdbc.update("""
                update inventory_location_stock set available_quantity = available_quantity - ?
                where product_id = ? and location_id = ? and condition = 'SELLABLE' and available_quantity >= ?
                """, allocation.quantity(), allocation.productId(), allocation.locationId(), allocation.quantity());
            if (updated != 1) throw new IllegalStateException("Saldo do local alterado durante a reserva.");
            jdbc.update("""
                insert into reservation_allocations(reservation_id, product_id, location_id, quantity) values (?, ?, ?, ?)
                """, reservationId, allocation.productId(), allocation.locationId(), allocation.quantity());
        }
    }

    List<StockAllocation> allocations(String reservationId) {
        return jdbc.query("""
            select product_id, location_id, quantity from reservation_allocations where reservation_id = ?
            order by product_id, location_id
            """, (rs, row) -> new StockAllocation(rs.getString(1), rs.getString(2), rs.getInt(3)), reservationId);
    }

    void validateRelease(Map<String, Integer> quantities, Map<String, Inventory> stocks, List<StockAllocation> allocations) {
        var allocated = allocations.stream().collect(Collectors.toMap(StockAllocation::productId, StockAllocation::quantity, Math::addExact));
        if (!allocated.equals(quantities)) throw new IllegalStateException("Alocação de reserva incompleta.");
        var balancesByProduct = new TreeMap<String, List<Balance>>();
        stocks.forEach((product, stock) -> balancesByProduct.put(product, sellableBalances(stock)));
        for (var allocation : allocations) {
            var balance = balancesByProduct.get(allocation.productId()).stream()
                .filter(row -> row.locationId().equals(allocation.locationId())).findFirst()
                .orElseThrow(() -> new IllegalStateException("Local da reserva não encontrado."));
            if ((long) balance.availableQuantity() + allocation.quantity() > Integer.MAX_VALUE) {
                throw new BusinessException("Liberação excede o limite do local de estoque.");
            }
        }
    }

    void release(List<StockAllocation> allocations) {
        for (var allocation : allocations) {
            int updated = jdbc.update("""
                update inventory_location_stock set available_quantity = available_quantity + ?
                where product_id = ? and location_id = ? and condition = 'SELLABLE' and available_quantity <= ?
                """, allocation.quantity(), allocation.productId(), allocation.locationId(), Integer.MAX_VALUE - allocation.quantity());
            if (updated != 1) throw new IllegalStateException("Saldo do local alterado durante a liberação.");
        }
    }

    public record Location(String id, String name) {}
    public record Balance(String locationId, StockCondition condition, int availableQuantity) {}
}
