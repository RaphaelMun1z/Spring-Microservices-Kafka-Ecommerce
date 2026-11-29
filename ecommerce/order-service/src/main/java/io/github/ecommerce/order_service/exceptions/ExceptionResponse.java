package io.github.ecommerce.order_service.exceptions;

import java.util.List;

public record ExceptionResponse(
    String timestamp,
    List<String> message,
    String details
) {
}