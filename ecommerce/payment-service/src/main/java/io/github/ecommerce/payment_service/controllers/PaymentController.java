package io.github.ecommerce.payment_service.controllers;

import io.github.ecommerce.payment_service.controllers.contracts.PaymentControllerContract;
import io.github.ecommerce.payment_service.dtos.req.ProcessPaymentReqDTO;
import io.github.ecommerce.payment_service.dtos.res.PaymentResDTO;
import io.github.ecommerce.payment_service.services.PaymentService;
import jakarta.validation.Valid;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/api/payments")
public class PaymentController implements PaymentControllerContract {
    private final PaymentService paymentService;

    public PaymentController(PaymentService paymentService) {
        this.paymentService = paymentService;
    }

    @Override
    @GetMapping(
        value = "/instance",
        produces = MediaType.TEXT_PLAIN_VALUE
    )
    public String getInstance() {
        return System.getenv()
            .getOrDefault("HOSTNAME", "payment-local");
    }

    @Override
    @PostMapping(
        consumes = MediaType.APPLICATION_JSON_VALUE,
        produces = MediaType.APPLICATION_JSON_VALUE
    )
    public ResponseEntity<PaymentResDTO> processPayment(
        @Valid @RequestBody ProcessPaymentReqDTO request
    ) {
        PaymentResDTO response =
            paymentService.processPayment(request);

        return ResponseEntity
            .status(HttpStatus.CREATED)
            .body(response);
    }

    @GetMapping("/orders/{orderId}")
    public PaymentResDTO getPaymentByOrder(@PathVariable String orderId) {
        return paymentService.findByOrderId(orderId);
    }

    @PostMapping("/orders/{orderId}/cancel")
    public PaymentResDTO cancelPending(@PathVariable String orderId) {
        return paymentService.cancel(orderId);
    }
}
