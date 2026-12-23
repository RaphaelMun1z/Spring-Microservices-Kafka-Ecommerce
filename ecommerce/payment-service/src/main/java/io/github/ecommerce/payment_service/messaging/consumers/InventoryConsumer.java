package io.github.ecommerce.payment_service.messaging.consumers;

import io.github.ecommerce.payment_service.messaging.SagaOutbox;
import io.github.ecommerce.payment_service.messaging.events.SagaMessage;
import io.github.ecommerce.payment_service.services.PaymentService;
import org.apache.kafka.clients.consumer.ConsumerRecord;
import org.springframework.kafka.annotation.KafkaListener;
import org.springframework.stereotype.Component;

@Component
public class InventoryConsumer {
    private final PaymentService service;
    private final SagaOutbox outbox;

    public InventoryConsumer(PaymentService service, SagaOutbox outbox) {
        this.service = service;
        this.outbox = outbox;
    }

    @KafkaListener(topics = SagaMessage.PAYMENT_TOPIC, containerFactory = "sagaListenerFactory")
    public void consume(ConsumerRecord<String, String> record) {
        service.consume(outbox.decode(record.key(), record.value()));
    }
}
