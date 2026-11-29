package io.github.ecommerce.payment_service.exceptions.models;

public class DuplicatedResourceException extends RuntimeException {
    public DuplicatedResourceException(String message) {
        super(message);
    }
}
