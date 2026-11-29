package io.github.ecommerce.inventory_service.exceptions.models;

public class BusinessException extends RuntimeException {
    public BusinessException(String message) {
        super(message);
    }
}
