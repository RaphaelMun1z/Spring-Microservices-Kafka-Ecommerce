package io.github.ecommerce.inventory_service;

import io.github.ecommerce.inventory_service.entities.Inventory;
import io.github.ecommerce.inventory_service.entities.Reservation;
import io.github.ecommerce.inventory_service.exceptions.models.BusinessException;
import org.junit.jupiter.api.Test;
import java.util.Map;
import static org.junit.jupiter.api.Assertions.*;

class InventoryDomainTests {
    @Test
    void cannotReserveBeyondBalance() {
        Inventory stock = new Inventory("P1", 3);
        stock.reserve(3);
        assertThrows(BusinessException.class, () -> stock.reserve(1));
        assertEquals(0, stock.getAvailableQuantity());
    }

    @Test
    void releaseIsIdempotentAndCannotFollowConfirmation() {
        Reservation reservation = new Reservation("O1", Map.of("P1", 1));
        assertTrue(reservation.release());
        assertFalse(reservation.release());
        assertThrows(BusinessException.class, reservation::confirm);
        Reservation confirmed = new Reservation("O2", Map.of("P1", 1));
        confirmed.confirm();
        confirmed.confirm();
        assertThrows(BusinessException.class, confirmed::release);
    }
}
