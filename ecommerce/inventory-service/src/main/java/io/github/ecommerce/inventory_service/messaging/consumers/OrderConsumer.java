package io.github.ecommerce.inventory_service.messaging.consumers;

import io.github.ecommerce.inventory_service.dtos.req.InventoryItemReqDTO;
import io.github.ecommerce.inventory_service.dtos.req.ReserveInventoryReqDTO;
import io.github.ecommerce.inventory_service.dtos.res.InventoryResDTO;
import io.github.ecommerce.inventory_service.messaging.events.InventoryReservedEvent;
import io.github.ecommerce.inventory_service.messaging.events.OrderCreatedEvent;
import io.github.ecommerce.inventory_service.messaging.producers.InventoryProducer;
import io.github.ecommerce.inventory_service.services.InventoryService;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.kafka.annotation.KafkaListener;
import org.springframework.stereotype.Component;

import java.util.List;
import java.util.UUID;

@Component
public class OrderConsumer {
    private static final Logger logger =
        LoggerFactory.getLogger(OrderConsumer.class);

    private final InventoryService inventoryService;
    private final InventoryProducer inventoryProducer;

    public OrderConsumer(
        InventoryService inventoryService,
        InventoryProducer inventoryProducer
    ) {
        this.inventoryService = inventoryService;
        this.inventoryProducer = inventoryProducer;
    }

    @KafkaListener(
        topics = "order.created",
        containerFactory = "orderCreatedListenerFactory"
    )
    public void consume(OrderCreatedEvent event) {

        logger.info(
            "Pedido recebido. Order ID: {}",
            event.orderId()
        );

        List<InventoryItemReqDTO> items = event.items()
            .stream()
            .map(item -> new InventoryItemReqDTO(
                item.productId(),
                item.quantity()
            ))
            .toList();

        ReserveInventoryReqDTO request =
            new ReserveInventoryReqDTO(
                event.orderId(),
                items
            );

        InventoryResDTO reservation =
            inventoryService.reserveInventory(request);

        InventoryReservedEvent reservedEvent =
            new InventoryReservedEvent(
                UUID.randomUUID().toString(),
                reservation.orderId(),
                reservation.id(),
                event.totalAmount(),
                event.paymentMethod(),
                reservation.reservedAt()
            );

        inventoryProducer
            .publishInventoryReserved(reservedEvent)
            .join();

        logger.info(
            "Reserva processada. Order ID: {} | Reservation ID: {}",
            reservation.orderId(),
            reservation.id()
        );
    }
}