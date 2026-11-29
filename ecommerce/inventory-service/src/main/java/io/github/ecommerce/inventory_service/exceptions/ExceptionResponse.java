package io.github.ecommerce.inventory_service.exceptions;

import io.swagger.v3.oas.annotations.media.Schema;

import java.util.List;

@Schema(description = "Resposta padronizada de erro da aplicação.")
public record ExceptionResponse(

    @Schema(
        description = "Data e horário da ocorrência em UTC.",
        example = "2026-11-29T04:30:00Z"
    )
    String timestamp,

    @Schema(
        description = "Mensagens relacionadas ao erro.",
        example = "[\"Recurso não encontrado.\"]"
    )
    List<String> message,

    @Schema(
        description = "Identificação do contexto do erro.",
        example = "/api/orders/{id}"
    )
    String details

) {
}