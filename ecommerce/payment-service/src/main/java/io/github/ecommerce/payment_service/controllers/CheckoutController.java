package io.github.ecommerce.payment_service.controllers;

import io.github.ecommerce.payment_service.dtos.req.StartCheckoutReqDTO;
import io.github.ecommerce.payment_service.dtos.res.CheckoutResDTO;
import io.github.ecommerce.payment_service.services.CheckoutService;
import jakarta.validation.Valid;
import org.springframework.http.CacheControl;
import org.springframework.http.ResponseEntity;
import org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationToken;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/api/payments")
public class CheckoutController {
    private final CheckoutService checkout;

    public CheckoutController(CheckoutService checkout) {
        this.checkout = checkout;
    }

    @PostMapping("/orders/{orderId}/checkout")
    public ResponseEntity<CheckoutResDTO> start(@PathVariable String orderId,
                                                JwtAuthenticationToken buyer,
                                                @Valid @RequestBody StartCheckoutReqDTO request) {
        return ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(checkout.start(orderId, buyer, request));
    }

    @GetMapping("/orders/{orderId}/checkout")
    public ResponseEntity<CheckoutResDTO> get(@PathVariable String orderId, JwtAuthenticationToken buyer) {
        return ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(checkout.find(orderId, buyer, "orders.read"));
    }

    @PostMapping("/webhooks/mercado-pago")
    public ResponseEntity<Void> notification(
        @RequestParam("data.id") String id,
        @RequestParam("type") String type,
        @RequestHeader(value = "x-request-id", required = false) String requestId,
        @RequestHeader(value = "x-signature", required = false) String signature) {
        checkout.receive(id, requestId, signature, type);
        return ResponseEntity.ok().build();
    }
}
