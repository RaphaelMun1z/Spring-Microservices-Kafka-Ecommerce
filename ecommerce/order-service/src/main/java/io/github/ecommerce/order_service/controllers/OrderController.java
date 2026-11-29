package io.github.ecommerce.order_service.controllers;

import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/orders")
public class OrderController {

    @GetMapping("/instance")
    public String getInstance() {
        return System.getenv()
            .getOrDefault("HOSTNAME", "order-local");
    }
}