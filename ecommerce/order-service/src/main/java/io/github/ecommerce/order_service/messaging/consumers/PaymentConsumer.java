package io.github.ecommerce.order_service.messaging.consumers;

import io.github.ecommerce.order_service.messaging.SagaOutbox;
import io.github.ecommerce.order_service.messaging.events.SagaMessage;
import io.github.ecommerce.order_service.services.OrderService;
import org.apache.kafka.clients.consumer.ConsumerRecord;
import org.springframework.kafka.annotation.KafkaListener;
import org.springframework.stereotype.Component;

@Component
public class PaymentConsumer {
    private final OrderService service;
    private final SagaOutbox outbox;

    public PaymentConsumer(OrderService service, SagaOutbox outbox) {
        this.service = service;
        this.outbox = outbox;
    }

    @KafkaListener(topics = SagaMessage.ORDER_TOPIC, containerFactory = "sagaListenerFactory")
    public void consume(ConsumerRecord<String, String> record) {
        service.consume(outbox.decode(record.key(), record.value()));
    }
}
