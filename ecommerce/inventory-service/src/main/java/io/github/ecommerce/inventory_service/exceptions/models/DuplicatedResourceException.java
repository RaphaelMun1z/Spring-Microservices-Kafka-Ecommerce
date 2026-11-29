package io.github.ecommerce.inventory_service.exceptions.models;

public class DuplicatedResourceException extends RuntimeException {
    public DuplicatedResourceException(String message) {
        super(message);
    }
}
