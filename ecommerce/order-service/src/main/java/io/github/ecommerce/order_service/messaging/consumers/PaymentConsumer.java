package io.github.ecommerce.order_service.messaging.consumers;

import io.github.ecommerce.order_service.messaging.events.PaymentCompletedEvent;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.kafka.annotation.KafkaListener;
import org.springframework.stereotype.Component;

@Component
public class PaymentConsumer {

    private static final Logger logger =
        LoggerFactory.getLogger(PaymentConsumer.class);

    @KafkaListener(
        topics = "payment.completed",
        containerFactory = "paymentCompletedListenerFactory"
    )
    public void consume(PaymentCompletedEvent event) {

        logger.info(
            "Pagamento confirmado. Order ID: {} | Payment ID: {}",
            event.orderId(),
            event.paymentId()
        );

        logger.info(
            "Fluxo do pedido concluído. Order ID: {} | Valor: {} | Método: {}",
            event.orderId(),
            event.amount(),
            event.paymentMethod()
        );
    }
}