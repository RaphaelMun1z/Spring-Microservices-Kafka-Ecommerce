package io.github.ecommerce.order_service.controllers;

import io.github.ecommerce.order_service.controllers.contracts.OrderControllerContract;
import io.github.ecommerce.order_service.dtos.req.CreateOrderReqDTO;
import io.github.ecommerce.order_service.dtos.res.OrderResDTO;
import io.github.ecommerce.order_service.services.OrderService;
import jakarta.validation.Valid;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/api/orders")
public class OrderController implements OrderControllerContract {
    private final OrderService orderService;

    public OrderController(OrderService orderService) {
        this.orderService = orderService;
    }

    @Override
    @GetMapping(
        value = "/instance",
        produces = MediaType.TEXT_PLAIN_VALUE
    )
    public String getInstance() {
        return System.getenv()
            .getOrDefault("HOSTNAME", "order-local");
    }

    @Override
    @PostMapping(
        consumes = MediaType.APPLICATION_JSON_VALUE,
        produces = MediaType.APPLICATION_JSON_VALUE
    )
    public ResponseEntity<OrderResDTO> createOrder(
        @Valid @RequestBody CreateOrderReqDTO request
    ) {
        OrderResDTO response = orderService.createOrder(request);

        return ResponseEntity
            .status(HttpStatus.CREATED)
            .body(response);
    }
}