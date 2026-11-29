package io.github.ecommerce.payment_service.exceptions.models;

public class BusinessException extends RuntimeException {
    public BusinessException(String message) {
        super(message);
    }
}
