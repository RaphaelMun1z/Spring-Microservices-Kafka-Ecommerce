package io.github.ecommerce.payment_service.services;

import io.github.ecommerce.payment_service.dtos.req.ProcessPaymentReqDTO;
import io.github.ecommerce.payment_service.dtos.res.PaymentResDTO;
import io.github.ecommerce.payment_service.entities.Payment;
import org.springframework.stereotype.Service;

@Service
public class PaymentService {
    public PaymentResDTO processPayment(
        ProcessPaymentReqDTO request
    ) {
        Payment payment = new Payment(
            request.orderId(),
            request.amount(),
            request.method()
        );

        payment.complete();

        return toResponse(payment);
    }

    private PaymentResDTO toResponse(Payment payment) {
        return new PaymentResDTO(
            payment.getId(),
            payment.getOrderId(),
            payment.getAmount(),
            payment.getMethod(),
            payment.getStatus(),
            payment.getCreatedAt(),
            payment.getUpdatedAt()
        );
    }
}