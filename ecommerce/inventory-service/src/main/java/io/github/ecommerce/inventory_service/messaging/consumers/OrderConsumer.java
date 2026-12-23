package io.github.ecommerce.inventory_service.messaging.consumers;

import io.github.ecommerce.inventory_service.messaging.SagaOutbox;
import io.github.ecommerce.inventory_service.messaging.events.SagaMessage;
import io.github.ecommerce.inventory_service.services.InventoryService;
import org.apache.kafka.clients.consumer.ConsumerRecord;
import org.springframework.kafka.annotation.KafkaListener;
import org.springframework.stereotype.Component;

@Component
public class OrderConsumer {
    private final InventoryService service;
    private final SagaOutbox outbox;

    public OrderConsumer(InventoryService service, SagaOutbox outbox) {
        this.service = service;
        this.outbox = outbox;
    }

    @KafkaListener(topics = SagaMessage.INVENTORY_TOPIC, containerFactory = "sagaListenerFactory")
    public void consume(ConsumerRecord<String, String> record) {
        service.consume(outbox.decode(record.key(), record.value()));
    }
}
