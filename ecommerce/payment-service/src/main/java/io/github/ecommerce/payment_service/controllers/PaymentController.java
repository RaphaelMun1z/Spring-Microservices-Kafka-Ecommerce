package io.github.ecommerce.payment_service.controllers;

import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/payments")
public class PaymentController {

    @GetMapping("/instance")
    public String getInstance() {
        return System.getenv()
            .getOrDefault("HOSTNAME", "payment-local");
    }
}