package io.github.ecommerce.order_service.messaging.producers;

import io.github.ecommerce.order_service.messaging.events.OrderCreatedEvent;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.kafka.core.KafkaTemplate;
import org.springframework.kafka.support.SendResult;
import org.springframework.stereotype.Component;

import java.util.concurrent.CompletableFuture;

@Component
public class OrderProducer {
    private static final Logger logger =
        LoggerFactory.getLogger(OrderProducer.class);

    private static final String TOPIC = "order.created";

    private final KafkaTemplate<String, Object> kafkaTemplate;

    public OrderProducer(KafkaTemplate<String, Object> kafkaTemplate) {
        this.kafkaTemplate = kafkaTemplate;
    }

    public CompletableFuture<SendResult<String, Object>> publishOrderCreated(
        OrderCreatedEvent event
    ) {
        return kafkaTemplate
            .send(TOPIC, event.orderId(), event)
            .whenComplete((result, exception) -> {
                if (exception != null) {
                    logger.error(
                        "Erro ao publicar pedido. Order ID: {}",
                        event.orderId(),
                        exception
                    );
                } else {
                    logger.info(
                        "Pedido publicado. Order ID: {} | Partição: {} | Offset: {}",
                        event.orderId(),
                        result.getRecordMetadata().partition(),
                        result.getRecordMetadata().offset()
                    );
                }
            });
    }
}