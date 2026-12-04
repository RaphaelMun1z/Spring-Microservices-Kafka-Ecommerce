package io.github.ecommerce.inventory_service.messaging.producers;

import io.github.ecommerce.inventory_service.messaging.events.InventoryReservedEvent;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.kafka.core.KafkaTemplate;
import org.springframework.kafka.support.SendResult;
import org.springframework.stereotype.Component;

import java.util.concurrent.CompletableFuture;

@Component
public class InventoryProducer {
    private static final Logger logger =
        LoggerFactory.getLogger(InventoryProducer.class);

    private static final String TOPIC = "inventory.reserved";

    private final KafkaTemplate<String, Object> kafkaTemplate;

    public InventoryProducer(KafkaTemplate<String, Object> kafkaTemplate) {
        this.kafkaTemplate = kafkaTemplate;
    }

    public CompletableFuture<SendResult<String, Object>> publishInventoryReserved(
        InventoryReservedEvent event
    ) {
        return kafkaTemplate
            .send(TOPIC, event.orderId(), event)
            .whenComplete((result, exception) -> {
                if (exception != null) {
                    logger.error(
                        "Erro ao publicar reserva de estoque. Order ID: {}",
                        event.orderId(),
                        exception
                    );
                } else {
                    logger.info(
                        "Estoque reservado. Order ID: {} | Partição: {} | Offset: {}",
                        event.orderId(),
                        result.getRecordMetadata().partition(),
                        result.getRecordMetadata().offset()
                    );
                }
            });
    }
}