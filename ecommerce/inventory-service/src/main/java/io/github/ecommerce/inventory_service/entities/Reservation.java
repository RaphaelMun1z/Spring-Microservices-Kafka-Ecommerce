package io.github.ecommerce.inventory_service.entities;

import io.github.ecommerce.inventory_service.exceptions.models.BusinessException;
import jakarta.persistence.*;
import java.time.Instant;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.UUID;

@Entity
@Table(name = "reservations")
public class Reservation {
    public enum Status { RESERVED, CONFIRMED, RELEASED }

    @Id
    @Column(length = 36)
    private String id;

    @Column(nullable = false, unique = true, length = 100)
    private String orderId;

    @ElementCollection
    @CollectionTable(name = "reservation_items", joinColumns = @JoinColumn(name = "reservation_id"))
    @MapKeyColumn(name = "product_id", length = 100)
    @Column(name = "quantity", nullable = false)
    private Map<String, Integer> items = new LinkedHashMap<>();

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 20)
    private Status status;

    @Column(nullable = false)
    private Instant reservedAt;

    @Column(nullable = false)
    private boolean sagaManaged;

    protected Reservation() {}

    public Reservation(String orderId, Map<String, Integer> items) {
        if (orderId == null || orderId.isBlank() || orderId.length() > 100 ||
            items == null || items.isEmpty() ||
            items.entrySet().stream().anyMatch(item -> item.getKey() == null ||
                item.getKey().isBlank() || item.getKey().length() > 100 ||
                item.getValue() == null || item.getValue() <= 0)) {
            throw new BusinessException("Dados de reserva inválidos.");
        }
        this.id = UUID.randomUUID().toString();
        this.orderId = orderId;
        this.items.putAll(items);
        this.status = Status.RESERVED;
        this.reservedAt = Instant.now();
    }

    public String getId() { return id; }
    public String getOrderId() { return orderId; }
    public Map<String, Integer> getItems() { return Map.copyOf(items); }
    public Status getStatus() { return status; }
    public Instant getReservedAt() { return reservedAt; }
    public boolean isSagaManaged() { return sagaManaged; }
    public void startSaga() { sagaManaged = true; }

    public void confirm() {
        if (status == Status.RELEASED) {
            throw new BusinessException("Reserva liberada não pode ser confirmada.");
        }
        status = Status.CONFIRMED;
    }

    public boolean release() {
        if (status == Status.CONFIRMED) {
            throw new BusinessException("Reserva confirmada não pode ser liberada.");
        }
        if (status == Status.RELEASED) {
            return false;
        }
        status = Status.RELEASED;
        return true;
    }
}
