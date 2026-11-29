package io.github.ecommerce.payment_service.exceptions.models;

public class NotFoundException extends RuntimeException {
    public NotFoundException(String message) {
        super(message);
    }
}
