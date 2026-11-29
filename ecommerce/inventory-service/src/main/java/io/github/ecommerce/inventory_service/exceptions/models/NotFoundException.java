package io.github.ecommerce.inventory_service.exceptions.models;

public class NotFoundException extends RuntimeException {
    public NotFoundException(String message) {
        super(message);
    }
}
