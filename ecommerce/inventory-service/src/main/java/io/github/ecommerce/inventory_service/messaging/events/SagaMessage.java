package io.github.ecommerce.inventory_service.messaging.events;

import java.math.BigDecimal;
import java.util.List;
import java.util.UUID;

/** Contrato JSON v1. A chave Kafka e a correlação são sempre orderId. */
public record SagaMessage(
    String eventId, String orderId, String causationId, Type type,
    List<Item> items, BigDecimal amount, String paymentMethod, String buyerSubject
) {
    public static final String INVENTORY_TOPIC = "ecommerce.inventory.commands.v1";
    public static final String PAYMENT_TOPIC = "ecommerce.payment.commands.v1";
    public static final String ORDER_TOPIC = "ecommerce.order.events.v1";

    public enum Type {
        RESERVE, RELEASE, CONFIRM, REGISTER_PAYMENT, CANCEL_PAYMENT,
        INVENTORY_RESERVED, INVENTORY_REJECTED, INVENTORY_RELEASED,
        PAYMENT_PENDING, PAYMENT_REJECTED, PAYMENT_CANCELLED, COMPENSATION_BLOCKED,
        PAYMENT_APPROVED, PAYMENT_REFUNDED, INVENTORY_CONFIRMED, INVENTORY_CONFIRMATION_FAILED
    }

    public record Item(String productId, int quantity) {}

    public SagaMessage {
        if (eventId == null || orderId == null || orderId.isBlank() || orderId.length() > 100 || type == null) {
            throw new IllegalArgumentException("Mensagem Saga inválida.");
        }
        UUID.fromString(eventId);
        if (causationId != null) {
            UUID.fromString(causationId);
        }
        items = items == null ? List.of() : List.copyOf(items);
    }

    public static SagaMessage create(String orderId, Type type, List<Item> items,
                                     BigDecimal amount, String paymentMethod) {
        return create(orderId, type, items, amount, paymentMethod, null);
    }

    public SagaMessage(String eventId, String orderId, String causationId, Type type,
                       List<Item> items, BigDecimal amount, String paymentMethod) {
        this(eventId, orderId, causationId, type, items, amount, paymentMethod, null);
    }

    public static SagaMessage create(String orderId, Type type, List<Item> items,
                                     BigDecimal amount, String paymentMethod, String buyerSubject) {
        return new SagaMessage(UUID.randomUUID().toString(), orderId, null, type, items, amount, paymentMethod, buyerSubject);
    }

    public SagaMessage reply(Type result) {
        return new SagaMessage(UUID.randomUUID().toString(), orderId, eventId, result, List.of(), null, null, null);
    }
}
