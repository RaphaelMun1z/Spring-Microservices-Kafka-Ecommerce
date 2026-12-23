package io.github.ecommerce.inventory_service.controllers.contracts;

import io.github.ecommerce.inventory_service.dtos.req.ReserveInventoryReqDTO;
import io.github.ecommerce.inventory_service.dtos.res.InventoryResDTO;
import io.github.ecommerce.inventory_service.exceptions.ExceptionResponse;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.media.Content;
import io.swagger.v3.oas.annotations.media.Schema;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.responses.ApiResponses;
import io.swagger.v3.oas.annotations.tags.Tag;
import org.springframework.http.ResponseEntity;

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
                schema = @Schema(implementation = String.class)
            )
        ),
        @ApiResponse(
            responseCode = "500",
            description = "Erro interno do servidor.",
            content = @Content(
                mediaType = "application/json",
                schema = @Schema(implementation = ExceptionResponse.class)
            )
        )
    })
    String getInstance();

    @Operation(
        summary = "Reservar estoque",
        description = "Registra uma reserva integral e reduz o saldo disponível."
    )
    @ApiResponses({
        @ApiResponse(
            responseCode = "201",
            description = "Reserva realizada com sucesso.",
            content = @Content(
                mediaType = "application/json",
                schema = @Schema(implementation = InventoryResDTO.class)
            )
        ),
        @ApiResponse(
            responseCode = "400",
            description = "Dados inválidos ou estoque insuficiente.",
            content = @Content(
                mediaType = "application/json",
                schema = @Schema(implementation = ExceptionResponse.class)
            )
        ),
        @ApiResponse(
            responseCode = "404",
            description = "Produto não encontrado.",
            content = @Content(
                mediaType = "application/json",
                schema = @Schema(implementation = ExceptionResponse.class)
            )
        ),
        @ApiResponse(
            responseCode = "500",
            description = "Erro interno do servidor.",
            content = @Content(
                mediaType = "application/json",
                schema = @Schema(implementation = ExceptionResponse.class)
            )
        )
    })
    ResponseEntity<InventoryResDTO> reserveInventory(
        ReserveInventoryReqDTO request
    );
}