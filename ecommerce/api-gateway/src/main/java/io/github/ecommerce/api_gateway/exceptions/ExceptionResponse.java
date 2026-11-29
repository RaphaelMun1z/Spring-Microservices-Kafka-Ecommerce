package io.github.ecommerce.api_gateway.exceptions;

import java.util.List;

public record ExceptionResponse(
    String timestamp,
    List<String> message,
    String details
) {
}