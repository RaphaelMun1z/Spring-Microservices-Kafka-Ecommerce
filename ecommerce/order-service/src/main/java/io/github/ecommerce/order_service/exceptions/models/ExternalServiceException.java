package io.github.ecommerce.order_service.exceptions.models;

public class ExternalServiceException extends RuntimeException {
    public ExternalServiceException(String message) {
        super(message);
    }
}