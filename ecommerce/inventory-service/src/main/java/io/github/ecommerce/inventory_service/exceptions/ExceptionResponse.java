package io.github.ecommerce.inventory_service.exceptions;

import java.util.List;

public record ExceptionResponse(
    String timestamp,
    List<String> message,
    String details
) {
}