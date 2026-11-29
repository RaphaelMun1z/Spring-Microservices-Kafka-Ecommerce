package io.github.ecommerce.api_gateway.controllers.contracts;

import io.github.ecommerce.api_gateway.exceptions.ExceptionResponse;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.media.Content;
import io.swagger.v3.oas.annotations.media.Schema;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.responses.ApiResponses;
import io.swagger.v3.oas.annotations.tags.Tag;

@Tag(
    name = "Gateway",
    description = "Operações próprias do API Gateway."
)
public interface GatewayControllerContract {

    @Operation(
        summary = "Identificar instância",
        description = "Retorna o identificador da instância do API Gateway."
    )
    @ApiResponses({
        @ApiResponse(
            responseCode = "200",
            description = "Instância identificada com sucesso.",
            content = @Content(
                mediaType = "text/plain",
                schema = @Schema(
                    implementation = String.class
                )
            )
        ),
        @ApiResponse(
            responseCode = "500",
            description = "Erro interno do servidor.",
            content = @Content(
                mediaType = "application/json",
                schema = @Schema(
                    implementation = ExceptionResponse.class
                )
            )
        )
    })
    String getInstance();
}