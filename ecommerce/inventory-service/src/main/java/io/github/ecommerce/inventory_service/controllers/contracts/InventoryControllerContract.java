package io.github.ecommerce.inventory_service.controllers.contracts;

import io.github.ecommerce.inventory_service.exceptions.ExceptionResponse;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.media.Content;
import io.swagger.v3.oas.annotations.media.Schema;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.responses.ApiResponses;
import io.swagger.v3.oas.annotations.tags.Tag;

@Tag(
    name = "Inventory",
    description = "Operações relacionadas ao estoque."
)
public interface InventoryControllerContract {

    @Operation(
        summary = "Identificar instância",
        description = "Retorna o identificador da instância do Inventory Service."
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