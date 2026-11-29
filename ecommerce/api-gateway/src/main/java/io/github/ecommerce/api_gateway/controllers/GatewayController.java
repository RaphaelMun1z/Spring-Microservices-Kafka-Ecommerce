package io.github.ecommerce.api_gateway.controllers;

import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/gateway")
public class GatewayController {

    @GetMapping("/instance")
    public String getInstance() {
        return System.getenv()
            .getOrDefault("HOSTNAME", "gateway-local");
    }
}