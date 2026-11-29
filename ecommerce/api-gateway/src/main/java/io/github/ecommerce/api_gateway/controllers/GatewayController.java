package io.github.ecommerce.api_gateway.controllers;

import io.github.ecommerce.api_gateway.controllers.contracts.GatewayControllerContract;
import org.springframework.http.MediaType;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/gateway")
public class GatewayController implements GatewayControllerContract {

    @Override
    @GetMapping(
        value = "/instance",
        produces = MediaType.TEXT_PLAIN_VALUE
    )
    public String getInstance() {
        return System.getenv()
            .getOrDefault("HOSTNAME", "gateway-local");
    }
}