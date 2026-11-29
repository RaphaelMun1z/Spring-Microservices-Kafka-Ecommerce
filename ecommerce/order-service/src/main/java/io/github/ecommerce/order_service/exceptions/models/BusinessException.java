package io.github.ecommerce.order_service.exceptions.models;

import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.ResponseStatus;

public class BusinessException extends RuntimeException {
    public BusinessException(String message) {
        super(message);
    }
}
