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
import org.springframework.data.web.PagedModel;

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
        @Valid @RequestBody CreateOrderReqDTO request,
        @RequestHeader(value = "Idempotency-Key", required = false) String idempotencyKey
    ) {
        OrderResDTO response = orderService.createOrder(request, idempotencyKey);

        return ResponseEntity
            .status(HttpStatus.CREATED)
            .body(response);
    }

    @PostMapping("/quote")
    public io.github.ecommerce.order_service.dtos.res.CheckoutQuoteResDTO quote(
        @Valid @RequestBody CreateOrderReqDTO request) {
        return orderService.quote(request);
    }

    @GetMapping("/{id}")
    public OrderResDTO getOrder(@PathVariable String id) {
        return orderService.findOrder(id);
    }

    @GetMapping
    public PagedModel<OrderResDTO> listOrders(@RequestParam(defaultValue = "0") int page,
        @RequestParam(defaultValue = "20") int size) {
        return new PagedModel<>(orderService.listOrders(page, size));
    }

    @PostMapping("/{id}/publish")
    public OrderResDTO publishOrder(@PathVariable String id) {
        return orderService.publishCreation(id);
    }

    @PostMapping("/{id}/cancel")
    public OrderResDTO cancelOrder(@PathVariable String id) {
        return orderService.requestCancellation(id);
    }

    @PostMapping("/{id}/refund")
    public OrderResDTO refundOrder(@PathVariable String id) {
        return orderService.requestRefund(id);
    }
}
