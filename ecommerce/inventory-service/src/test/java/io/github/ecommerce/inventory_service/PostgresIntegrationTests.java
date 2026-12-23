package io.github.ecommerce.inventory_service;

import io.github.ecommerce.inventory_service.entities.StockCondition;
import io.github.ecommerce.inventory_service.services.InventoryService;
import io.github.ecommerce.inventory_service.services.StockService;
import io.github.ecommerce.inventory_service.services.StockLocations;
import io.github.ecommerce.inventory_service.repositories.InventoryRepository;
import io.github.ecommerce.inventory_service.dtos.req.*;
import io.github.ecommerce.inventory_service.exceptions.models.*;
import io.github.ecommerce.inventory_service.messaging.events.SagaMessage;
import io.github.ecommerce.inventory_service.messaging.events.SagaMessage.Type;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.Executors;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import static org.junit.jupiter.api.Assertions.*;

@EnabledIfEnvironmentVariable(named = "RUN_POSTGRES_TESTS", matches = "true")
@SpringBootTest(properties = {
    "spring.datasource.url=${TEST_DATABASE_URL}",
    "spring.datasource.username=${TEST_DATABASE_USERNAME}",
    "spring.datasource.password=${TEST_DATABASE_PASSWORD}",
    "spring.kafka.listener.auto-startup=false"
})
class PostgresIntegrationTests {
    @Autowired InventoryService service;
    @Autowired InventoryRepository inventory;
    @Autowired JdbcTemplate jdbc;
    @Autowired StockService stocks;
    @Autowired StockLocations locations;

    @Test
    void adjustsAvailableStockWithIdempotencyAndNoNegativeBalance() {
        String product = UUID.randomUUID().toString();
        UUID first = UUID.randomUUID();
        assertEquals(5, stocks.adjust(product, first, 5).availableQuantity());
        assertEquals(3, stocks.adjust(product, UUID.randomUUID(), -2).availableQuantity());
        assertEquals(5, stocks.adjust(product, first, 5).availableQuantity());
        assertEquals(3, stocks.find(product).availableQuantity());
        assertThrows(DuplicatedResourceException.class, () -> stocks.adjust(product, first, 6));
        assertThrows(BusinessException.class, () -> stocks.adjust(product, UUID.randomUUID(), -4));
        assertEquals(3, stocks.find(product).availableQuantity());
    }

    @Test
    void adjustmentLeavesCapacityForOpenReservations() {
        String product = UUID.randomUUID().toString();
        String order = UUID.randomUUID().toString();
        stocks.adjust(product, UUID.randomUUID(), Integer.MAX_VALUE);
        service.reserveInventory(request(order, product));
        assertThrows(BusinessException.class, () -> stocks.adjust(product, UUID.randomUUID(), 1));
        service.release(order);
        assertEquals(Integer.MAX_VALUE, stocks.find(product).availableQuantity());
    }

    @Test
    void sagaReservationIsProtectedAndReleasePreventsLateReservation() {
        String product = UUID.randomUUID().toString();
        String order = UUID.randomUUID().toString();
        stocks.adjust(product, UUID.randomUUID(), 2);
        var items = List.of(new SagaMessage.Item(product, 1));
        var reserve = SagaMessage.create(order, Type.RESERVE, items, null, null);
        service.consume(reserve);
        service.consume(reserve);
        assertEquals(1, inventory.findById(product).orElseThrow().getAvailableQuantity());
        assertThrows(BusinessException.class, () -> service.confirm(order));
        assertThrows(BusinessException.class, () -> service.release(order));
        var release = SagaMessage.create(order, Type.RELEASE, items, null, null);
        service.consume(release);
        service.consume(release);
        service.consume(reserve);
        assertEquals(2, inventory.findById(product).orElseThrow().getAvailableQuantity());
        assertEquals(1, jdbc.queryForObject("select count(*) from saga_outbox where order_id = ? and message_type = 'INVENTORY_RESERVED'", Integer.class, order));

        String cancelled = UUID.randomUUID().toString();
        service.consume(SagaMessage.create(cancelled, Type.RELEASE, items, null, null));
        service.consume(SagaMessage.create(cancelled, Type.RESERVE, items, null, null));
        assertThrows(BusinessException.class, () -> service.reserveInventory(request(cancelled, product)));
        assertEquals(2, inventory.findById(product).orElseThrow().getAvailableQuantity());
    }

    @Test
    void confirmsSagaReservationExactlyOnceAfterPayment() {
        String product = UUID.randomUUID().toString();
        String order = UUID.randomUUID().toString();
        stocks.adjust(product, UUID.randomUUID(), 2);
        var items = List.of(new SagaMessage.Item(product, 1));
        service.consume(SagaMessage.create(order, Type.RESERVE, items, null, null));
        var command = SagaMessage.create(order, Type.CONFIRM, items, null, null);
        service.consume(command);
        service.consume(command);
        assertEquals(io.github.ecommerce.inventory_service.entities.Reservation.Status.CONFIRMED,
            service.findReservation(order).status());
        assertEquals(1, inventory.findById(product).orElseThrow().getAvailableQuantity());
        assertEquals(1, jdbc.queryForObject("select count(*) from saga_outbox where order_id = ? and message_type = 'INVENTORY_CONFIRMED'", Integer.class, order));
        service.consume(SagaMessage.create(order, Type.RELEASE, items, null, null));
        assertEquals(1, inventory.findById(product).orElseThrow().getAvailableQuantity());
    }

    @Test
    void sagaRejectionDoesNotCommitPartialStockChanges() {
        String product = "A-" + UUID.randomUUID();
        String order = UUID.randomUUID().toString();
        stocks.adjust(product, UUID.randomUUID(), 2);
        var items = List.of(new SagaMessage.Item(product, 1), new SagaMessage.Item("Z-" + UUID.randomUUID(), 1));
        service.consume(SagaMessage.create(order, Type.RESERVE, items, null, null));
        assertEquals(2, inventory.findById(product).orElseThrow().getAvailableQuantity());
        assertThrows(NotFoundException.class, () -> service.findReservation(order));
        assertEquals(1, jdbc.queryForObject("select count(*) from saga_outbox where order_id = ? and message_type = 'INVENTORY_REJECTED'", Integer.class, order));
    }

    @Test
    void reservesAtomicallyAndHandlesConcurrentDemand() throws Exception {
        String product = UUID.randomUUID().toString();
        stocks.adjust(product, UUID.randomUUID(), 1);
        String first = UUID.randomUUID().toString();
        String second = UUID.randomUUID().toString();
        try (var executor = Executors.newFixedThreadPool(2)) {
            var results = executor.invokeAll(List.of(
                () -> tryReserve(first, product),
                () -> tryReserve(second, product)
            ));
            int successes = 0;
            for (var result : results) {
                if ((Boolean) result.get()) successes++;
            }
            assertEquals(1, successes);
        }
        assertEquals(0, inventory.findById(product).orElseThrow().getAvailableQuantity());
        String winner;
        try {
            service.findReservation(first);
            winner = first;
        } catch (NotFoundException e) {
            winner = second;
        }
        var repeated = service.reserveInventory(request(winner, product));
        assertEquals(service.findReservation(winner).id(), repeated.id());
        service.release(winner);
        service.release(winner);
        assertEquals(1, inventory.findById(product).orElseThrow().getAvailableQuantity());
    }

    @Test
    void rollsBackAllItemsIfOneIsUnavailable() {
        String product = "A-" + UUID.randomUUID();
        stocks.adjust(product, UUID.randomUUID(), 3);
        var request = new ReserveInventoryReqDTO(UUID.randomUUID().toString(), List.of(
            new InventoryItemReqDTO(product, 2),
            new InventoryItemReqDTO("Z-" + UUID.randomUUID(), 1)));
        assertThrows(NotFoundException.class, () -> service.reserveInventory(request));
        assertEquals(3, inventory.findById(product).orElseThrow().getAvailableQuantity());
    }

    @Test
    void concurrentDuplicateReservationDecrementsOnlyOnce() throws Exception {
        String product = UUID.randomUUID().toString();
        String order = UUID.randomUUID().toString();
        stocks.adjust(product, UUID.randomUUID(), 2);
        try (var executor = Executors.newFixedThreadPool(2)) {
            var request = request(order, product);
            var one = executor.submit(() -> service.reserveInventory(request));
            var two = executor.submit(() -> service.reserveInventory(request));
            assertEquals(one.get().id(), two.get().id());
        }
        assertEquals(1, inventory.findById(product).orElseThrow().getAvailableQuantity());
        service.confirm(order);
        assertThrows(BusinessException.class, () -> service.release(order));
        assertEquals(1, inventory.findById(product).orElseThrow().getAvailableQuantity());
    }

    @Test
    void prefersOneLocationForAllItemsAndRestoresExactlyThatLocation() {
        String location = "loc-" + UUID.randomUUID();
        String first = UUID.randomUUID().toString();
        String second = UUID.randomUUID().toString();
        String order = UUID.randomUUID().toString();
        locations.save(location, "Secundário");
        stocks.adjust(first, UUID.randomUUID(), 1);
        stocks.adjust(second, UUID.randomUUID(), 1);
        stocks.adjust(first, UUID.randomUUID(), 3, location, StockCondition.SELLABLE);
        stocks.adjust(second, UUID.randomUUID(), 2, location, StockCondition.SELLABLE);
        var reservation = service.reserveInventory(new ReserveInventoryReqDTO(order,
            List.of(new InventoryItemReqDTO(first, 2), new InventoryItemReqDTO(second, 2))));
        assertEquals(2, reservation.allocations().size());
        assertTrue(reservation.allocations().stream().allMatch(allocation -> allocation.locationId().equals(location)));
        assertEquals(2, stocks.find(first).availableQuantity());
        assertEquals(1, quantity(first, StockLocations.DEFAULT_LOCATION, StockCondition.SELLABLE));
        assertEquals(1, quantity(first, location, StockCondition.SELLABLE));
        service.release(order);
        service.release(order);
        assertEquals(3, quantity(first, location, StockCondition.SELLABLE));
        assertEquals(2, quantity(second, location, StockCondition.SELLABLE));
        assertEquals(1, quantity(second, StockLocations.DEFAULT_LOCATION, StockCondition.SELLABLE));
    }

    @Test
    void splitsSagaReservationAcrossLocationsWithoutSellingDamagedOrOpenBoxStock() {
        String location = "loc-" + UUID.randomUUID();
        String product = UUID.randomUUID().toString();
        String order = UUID.randomUUID().toString();
        locations.save(location, "Secundário");
        stocks.adjust(product, UUID.randomUUID(), 2);
        UUID adjustment = UUID.randomUUID();
        stocks.adjust(product, adjustment, 2, location, StockCondition.SELLABLE);
        assertEquals(4, stocks.adjust(product, adjustment, 2, location, StockCondition.SELLABLE).availableQuantity());
        assertThrows(DuplicatedResourceException.class, () -> stocks.adjust(product, adjustment, 2, location, StockCondition.OPEN_BOX));
        assertThrows(BusinessException.class, () -> stocks.adjust(product, UUID.randomUUID(), -3));
        assertEquals(4, stocks.find(product).availableQuantity());
        stocks.adjust(product, UUID.randomUUID(), 5, location, StockCondition.DAMAGED);
        stocks.adjust(product, UUID.randomUUID(), 5, location, StockCondition.OPEN_BOX);
        assertEquals(4, stocks.find(product).availableQuantity());

        var items = List.of(new SagaMessage.Item(product, 3));
        var reserve = SagaMessage.create(order, Type.RESERVE, items, null, null);
        service.consume(reserve);
        service.consume(reserve);
        var reservation = service.findReservation(order);
        assertEquals(3, reservation.allocations().stream().mapToInt(a -> a.quantity()).sum());
        assertEquals(2, reservation.allocations().size());
        assertEquals(1, stocks.find(product).availableQuantity());
        assertEquals(5, quantity(product, location, StockCondition.DAMAGED));
        assertEquals(5, quantity(product, location, StockCondition.OPEN_BOX));

        var release = SagaMessage.create(order, Type.RELEASE, items, null, null);
        service.consume(release);
        service.consume(release);
        assertEquals(4, stocks.find(product).availableQuantity());
        assertEquals(2, quantity(product, location, StockCondition.SELLABLE));
        assertEquals(2, quantity(product, StockLocations.DEFAULT_LOCATION, StockCondition.SELLABLE));
        assertEquals(1, jdbc.queryForObject("select count(*) from saga_outbox where order_id = ? and message_type = 'INVENTORY_RELEASED'",
            Integer.class, order));
    }

    @Test
    void doesNotOfferNonSellableStockForANewSku() {
        String product = UUID.randomUUID().toString();
        stocks.adjust(product, UUID.randomUUID(), 3, StockLocations.DEFAULT_LOCATION, StockCondition.OPEN_BOX);
        assertFalse(stocks.available(product));
        assertEquals(0, stocks.find(product).availableQuantity());
        assertThrows(BusinessException.class, () -> service.reserveInventory(request(UUID.randomUUID().toString(), product)));
    }

    private int quantity(String product, String location, StockCondition condition) {
        return stocks.findLocations(product).stream().filter(balance -> balance.locationId().equals(location) && balance.condition() == condition)
            .mapToInt(StockLocations.Balance::availableQuantity).sum();
    }

    private boolean tryReserve(String order, String product) {
        try {
            service.reserveInventory(request(order, product));
            return true;
        } catch (BusinessException e) {
            return false;
        }
    }

    private ReserveInventoryReqDTO request(String order, String product) {
        return new ReserveInventoryReqDTO(order, List.of(new InventoryItemReqDTO(product, 1)));
    }
}
