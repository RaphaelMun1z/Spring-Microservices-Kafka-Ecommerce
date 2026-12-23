package io.github.ecommerce.inventory_service.services;

import io.github.ecommerce.inventory_service.dtos.req.InventoryItemReqDTO;
import io.github.ecommerce.inventory_service.dtos.req.ReserveInventoryReqDTO;
import io.github.ecommerce.inventory_service.dtos.res.InventoryItemResDTO;
import io.github.ecommerce.inventory_service.dtos.res.InventoryResDTO;
import io.github.ecommerce.inventory_service.entities.Inventory;
import io.github.ecommerce.inventory_service.entities.Reservation;
import io.github.ecommerce.inventory_service.exceptions.models.BusinessException;
import io.github.ecommerce.inventory_service.exceptions.models.DuplicatedResourceException;
import io.github.ecommerce.inventory_service.exceptions.models.NotFoundException;
import io.github.ecommerce.inventory_service.repositories.InventoryRepository;
import io.github.ecommerce.inventory_service.repositories.ReservationRepository;
import org.springframework.stereotype.Service;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.validation.annotation.Validated;
import jakarta.validation.Valid;
import io.github.ecommerce.inventory_service.messaging.SagaOutbox;
import io.github.ecommerce.inventory_service.messaging.events.SagaMessage;
import io.github.ecommerce.inventory_service.messaging.events.SagaMessage.Type;
import jakarta.validation.Validator;
import java.util.Map;
import java.util.TreeMap;

@Service
@Validated
public class InventoryService {
    private final InventoryRepository inventory;
    private final ReservationRepository reservations;
    private final JdbcTemplate jdbc;
    private final SagaOutbox outbox;
    private final Validator validator;
    private final StockLocations locations;

    public InventoryService(InventoryRepository inventory, ReservationRepository reservations, JdbcTemplate jdbc, SagaOutbox outbox,
        Validator validator, StockLocations locations) {
        this.inventory = inventory;
        this.reservations = reservations;
        this.jdbc = jdbc;
        this.outbox = outbox;
        this.validator = validator;
        this.locations = locations;
    }

    @Transactional
    public InventoryResDTO reserveInventory(@Valid ReserveInventoryReqDTO request) {
        lockOrderKey(request.orderId());
        return toResponse(reserve(request.orderId(), groupItems(request)));
    }

    private Reservation reserve(String orderId, Map<String, Integer> quantities) {
        var existing = reservations.lockByOrderId(orderId);
        if (existing.isPresent()) {
            Reservation reservation = existing.get();
            if (!reservation.getItems().equals(quantities)) {
                throw new DuplicatedResourceException("Pedido já possui outra reserva.");
            }
            return reservation;
        }
        if (Boolean.TRUE.equals(jdbc.queryForObject(
            "select exists(select 1 from saga_closed_orders where order_id = ?)", Boolean.class, orderId))) {
            throw new BusinessException("Pedido encerrado.");
        }

        // Valida todos os itens sob locks antes de modificar qualquer saldo.
        var stocks = new TreeMap<String, Inventory>();
        quantities.forEach((productId, quantity) -> {
            Inventory stock = lockStock(productId);
            if (quantity > stock.getAvailableQuantity()) {
                throw new BusinessException("Quantidade solicitada indisponível em estoque.");
            }
            stocks.put(productId, stock);
        });
        var allocations = locations.plan(quantities, stocks);
        quantities.forEach((productId, quantity) -> stocks.get(productId).reserve(quantity));
        var reservation = reservations.saveAndFlush(new Reservation(orderId, quantities));
        locations.reserve(reservation.getId(), allocations);
        return reservation;
    }

    @Transactional
    public void consume(SagaMessage message) {
        if (message.causationId() != null) {
            throw new IllegalArgumentException("Comando não pode ser uma resposta.");
        }
        if (message.type() != Type.RESERVE && message.type() != Type.RELEASE && message.type() != Type.CONFIRM) {
            throw new IllegalArgumentException("Comando não reconhecido pelo Inventory.");
        }
        var request = new ReserveInventoryReqDTO(message.orderId(), message.items().stream()
            .map(item -> new InventoryItemReqDTO(item.productId(), item.quantity())).toList());
        if (!validator.validate(request).isEmpty()) {
            throw new IllegalArgumentException("Itens do comando inválidos.");
        }
        if (!outbox.accept(message)) {
            return;
        }
        lockOrderKey(message.orderId());
        Type result = switch (message.type()) {
            case RESERVE -> reserveForSaga(request);
            case RELEASE -> releaseForSaga(request);
            case CONFIRM -> confirmForSaga(request);
            default -> throw new IllegalArgumentException("Comando inválido.");
        };
        outbox.enqueue(SagaMessage.ORDER_TOPIC, message.reply(result));
    }

    private Type reserveForSaga(ReserveInventoryReqDTO request) {
        try {
            Reservation reservation = reserve(request.orderId(), groupItems(request));
            if (reservation.getStatus() != Reservation.Status.RESERVED) {
                return Type.INVENTORY_REJECTED;
            }
            reservation.startSaga();
            return Type.INVENTORY_RESERVED;
        } catch (BusinessException | NotFoundException | DuplicatedResourceException e) {
            return Type.INVENTORY_REJECTED;
        }
    }

    private Type releaseForSaga(ReserveInventoryReqDTO request) {
        var existing = reservations.lockByOrderId(request.orderId());
        if (existing.isPresent()) {
            Reservation reservation = existing.get();
            if (!reservation.getItems().equals(groupItems(request)) ||
                reservation.getStatus() == Reservation.Status.CONFIRMED) {
                return Type.COMPENSATION_BLOCKED;
            }
            reservation.startSaga();
            try {
                releaseReservation(reservation);
            } catch (BusinessException | NotFoundException e) {
                return Type.COMPENSATION_BLOCKED;
            }
        }
        jdbc.update("insert into saga_closed_orders(order_id) values (?) on conflict do nothing", request.orderId());
        return Type.INVENTORY_RELEASED;
    }

    private Type confirmForSaga(ReserveInventoryReqDTO request) {
        var existing = reservations.lockByOrderId(request.orderId());
        if (existing.isEmpty()) return Type.INVENTORY_CONFIRMATION_FAILED;
        Reservation reservation = existing.get();
        if (!reservation.isSagaManaged() || !reservation.getItems().equals(groupItems(request)) ||
            reservation.getStatus() == Reservation.Status.RELEASED) return Type.INVENTORY_CONFIRMATION_FAILED;
        reservation.confirm();
        return Type.INVENTORY_CONFIRMED;
    }

    @Transactional(readOnly = true)
    public InventoryResDTO findReservation(String orderId) {
        return toResponse(reservations.findByOrderId(orderId)
            .orElseThrow(() -> new NotFoundException("Reserva não encontrada.")));
    }

    @Transactional
    public InventoryResDTO confirm(String orderId) {
        Reservation reservation = lockReservation(orderId);
        requireManualReservation(reservation);
        reservation.confirm();
        return toResponse(reservation);
    }

    @Transactional
    public InventoryResDTO release(String orderId) {
        Reservation reservation = lockReservation(orderId);
        requireManualReservation(reservation);
        releaseReservation(reservation);
        return toResponse(reservation);
    }

    private void requireManualReservation(Reservation reservation) {
        if (reservation.isSagaManaged()) {
            throw new BusinessException("Reserva gerenciada pelo pedido. Utilize o fluxo do pedido.");
        }
    }

    private void releaseReservation(Reservation reservation) {
        if (reservation.getStatus() == Reservation.Status.RELEASED) {
            return;
        }
        if (reservation.getStatus() == Reservation.Status.CONFIRMED) {
            throw new BusinessException("Reserva confirmada não pode ser liberada.");
        }
        var stocks = new TreeMap<String, Inventory>();
        new TreeMap<>(reservation.getItems()).forEach((productId, quantity) -> {
            Inventory stock = lockStock(productId);
            if ((long) stock.getAvailableQuantity() + quantity > Integer.MAX_VALUE) {
                throw new BusinessException("Liberação excede o limite de estoque.");
            }
            stocks.put(productId, stock);
        });
        var allocations = locations.allocations(reservation.getId());
        locations.validateRelease(reservation.getItems(), stocks, allocations);
        reservation.release();
        reservation.getItems().forEach((productId, quantity) -> stocks.get(productId).release(quantity));
        locations.release(allocations);
    }

    private Inventory lockStock(String productId) {
        return inventory.lockByProductId(productId)
            .orElseThrow(() -> new NotFoundException("Produto não encontrado."));
    }

    private Reservation lockReservation(String orderId) {
        lockOrderKey(orderId);
        return reservations.lockByOrderId(orderId)
            .orElseThrow(() -> new NotFoundException("Reserva não encontrada."));
    }

    private void lockOrderKey(String orderId) {
        jdbc.query("select pg_advisory_xact_lock(hashtextextended(?, 0))", rs -> null, orderId);
    }

    private Map<String, Integer> groupItems(ReserveInventoryReqDTO request) {
        Map<String, Integer> quantities = new TreeMap<>();
        for (InventoryItemReqDTO item : request.items()) {
            try {
                quantities.merge(item.productId(), item.quantity(), Math::addExact);
            } catch (ArithmeticException exception) {
                throw new BusinessException("Quantidade total solicitada inválida.");
            }
        }
        return quantities;
    }

    private InventoryResDTO toResponse(Reservation reservation) {
        var items = new TreeMap<>(reservation.getItems()).entrySet().stream()
            .map(entry -> new InventoryItemResDTO(entry.getKey(), entry.getValue()))
            .toList();
        return new InventoryResDTO(reservation.getId(), reservation.getOrderId(), items,
            reservation.getReservedAt(), reservation.getStatus(), locations.allocations(reservation.getId()));
    }
}
