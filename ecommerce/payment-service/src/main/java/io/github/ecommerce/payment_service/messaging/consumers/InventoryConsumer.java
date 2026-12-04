package io.github.ecommerce.payment_service.messaging.consumers;

import io.github.ecommerce.payment_service.dtos.req.ProcessPaymentReqDTO;
import io.github.ecommerce.payment_service.dtos.res.PaymentResDTO;
import io.github.ecommerce.payment_service.enums.PaymentMethodEnum;
import io.github.ecommerce.payment_service.messaging.events.InventoryReservedEvent;
import io.github.ecommerce.payment_service.messaging.events.PaymentCompletedEvent;
import io.github.ecommerce.payment_service.messaging.producers.PaymentProducer;
import io.github.ecommerce.payment_service.services.PaymentService;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.kafka.annotation.KafkaListener;
import org.springframework.stereotype.Component;

import java.util.UUID;

@Component
public class InventoryConsumer {

    private static final Logger logger =
        LoggerFactory.getLogger(InventoryConsumer.class);

    private final PaymentService paymentService;
    private final PaymentProducer paymentProducer;

    public InventoryConsumer(
        PaymentService paymentService,
        PaymentProducer paymentProducer
    ) {
        this.paymentService = paymentService;
        this.paymentProducer = paymentProducer;
    }

    @KafkaListener(
        topics = "inventory.reserved",
        containerFactory = "inventoryReservedListenerFactory"
    )
    public void consume(InventoryReservedEvent event) {

        logger.info(
            "Reserva recebida. Order ID: {} | Reservation ID: {}",
            event.orderId(),
            event.reservationId()
        );

        ProcessPaymentReqDTO request =
            new ProcessPaymentReqDTO(
                event.orderId(),
                event.totalAmount(),
                PaymentMethodEnum.valueOf(
                    event.paymentMethod()
                )
            );

        PaymentResDTO payment =
            paymentService.processPayment(request);

        PaymentCompletedEvent completedEvent =
            new PaymentCompletedEvent(
                UUID.randomUUID().toString(),
                payment.orderId(),
                payment.id(),
                payment.amount(),
                payment.method().name(),
                payment.updatedAt()
            );

        paymentProducer
            .publishPaymentCompleted(completedEvent)
            .join();

        logger.info(
            "Pagamento processado. Order ID: {} | Payment ID: {}",
            payment.orderId(),
            payment.id()
        );
    }
}