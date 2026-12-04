package io.github.ecommerce.payment_service.messaging.producers;

import io.github.ecommerce.payment_service.messaging.events.PaymentCompletedEvent;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.kafka.core.KafkaTemplate;
import org.springframework.kafka.support.SendResult;
import org.springframework.stereotype.Component;

import java.util.concurrent.CompletableFuture;

@Component
public class PaymentProducer {
    private static final Logger logger =
        LoggerFactory.getLogger(PaymentProducer.class);

    private static final String TOPIC = "payment.completed";

    private final KafkaTemplate<String, Object> kafkaTemplate;

    public PaymentProducer(KafkaTemplate<String, Object> kafkaTemplate) {
        this.kafkaTemplate = kafkaTemplate;
    }

    public CompletableFuture<SendResult<String, Object>> publishPaymentCompleted(
        PaymentCompletedEvent event
    ) {
        return kafkaTemplate
            .send(TOPIC, event.orderId(), event)
            .whenComplete((result, exception) -> {
                if (exception != null) {
                    logger.error(
                        "Erro ao publicar pagamento. Order ID: {}",
                        event.orderId(),
                        exception
                    );
                } else {
                    logger.info(
                        "Pagamento publicado. Order ID: {} | Partição: {} | Offset: {}",
                        event.orderId(),
                        result.getRecordMetadata().partition(),
                        result.getRecordMetadata().offset()
                    );
                }
            });
    }
}