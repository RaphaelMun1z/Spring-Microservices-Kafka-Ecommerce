package io.github.ecommerce.order_service.services;

import io.github.ecommerce.order_service.dtos.req.CreateOrderReqDTO;
import io.github.ecommerce.order_service.dtos.req.OrderItemReqDTO;
import io.github.ecommerce.order_service.dtos.res.OrderItemResDTO;
import io.github.ecommerce.order_service.dtos.res.OrderResDTO;
import io.github.ecommerce.order_service.entities.Order;
import io.github.ecommerce.order_service.entities.OrderItem;
import io.github.ecommerce.order_service.exceptions.models.ExternalServiceException;
import io.github.ecommerce.order_service.exceptions.models.NotFoundException;
import io.github.ecommerce.order_service.messaging.events.OrderCreatedEvent;
import io.github.ecommerce.order_service.messaging.events.OrderItemEvent;
import io.github.ecommerce.order_service.messaging.producers.OrderProducer;
import org.springframework.stereotype.Service;

import java.math.BigDecimal;
import java.util.List;
import java.util.Map;
import java.util.UUID;

@Service
public class OrderService {
    private static final Map<String, BigDecimal> PRODUCT_PRICES = Map.of(
        "PROD-001", new BigDecimal("150.00"),
        "PROD-002", new BigDecimal("200.00"),
        "PROD-003", new BigDecimal("350.00"),
        "PROD-004", new BigDecimal("89.90"),
        "PROD-005", new BigDecimal("49.90")
    );

    private final OrderProducer orderProducer;

    public OrderService(OrderProducer orderProducer) {
        this.orderProducer = orderProducer;
    }

    public OrderResDTO createOrder(CreateOrderReqDTO request) {
        List<OrderItem> items = request.items()
            .stream()
            .map(this::createOrderItem)
            .toList();

        Order order = new Order(
            items,
            request.paymentMethod()
        );

        publishOrderCreated(order);

        return toResponse(order);
    }

    private OrderItem createOrderItem(OrderItemReqDTO request) {
        BigDecimal unitPrice = getProductPrice(request.productId());

        return new OrderItem(
            request.productId(),
            request.quantity(),
            unitPrice
        );
    }

    private BigDecimal getProductPrice(String productId) {

        BigDecimal price = PRODUCT_PRICES.get(productId);

        if (price == null) {
            throw new NotFoundException(
                "Produto não encontrado."
            );
        }

        return price;
    }

    private void publishOrderCreated(Order order) {
        List<OrderItemEvent> items = order.getItems()
            .stream()
            .map(item -> new OrderItemEvent(
                item.getProductId(),
                item.getQuantity()
            ))
            .toList();

        OrderCreatedEvent event = new OrderCreatedEvent(
            UUID.randomUUID().toString(),
            order.getId(),
            items,
            order.getTotalAmount(),
            order.getPaymentMethod().name(),
            order.getCreatedAt()
        );

        try {
            orderProducer
                .publishOrderCreated(event)
                .join();

        } catch (RuntimeException exception) {
            throw new ExternalServiceException(
                "Não foi possível publicar o evento de criação do pedido.",
                exception
            );
        }
    }

    private OrderResDTO toResponse(Order order) {

        List<OrderItemResDTO> items = order.getItems()
            .stream()
            .map(this::toItemResponse)
            .toList();

        return new OrderResDTO(
            order.getId(),
            items,
            order.getTotalAmount(),
            order.getPaymentMethod(),
            order.getStatus(),
            order.getCreatedAt(),
            order.getUpdatedAt()
        );
    }

    private OrderItemResDTO toItemResponse(OrderItem item) {

        return new OrderItemResDTO(
            item.getId(),
            item.getProductId(),
            item.getQuantity(),
            item.getUnitPrice(),
            item.getSubtotal()
        );
    }
}