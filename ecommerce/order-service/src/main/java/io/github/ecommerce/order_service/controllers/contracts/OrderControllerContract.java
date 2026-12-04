package io.github.ecommerce.order_service.controllers.contracts;

import io.github.ecommerce.order_service.dtos.req.CreateOrderReqDTO;
import io.github.ecommerce.order_service.dtos.res.OrderResDTO;
import io.github.ecommerce.order_service.exceptions.ExceptionResponse;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.media.Content;
import io.swagger.v3.oas.annotations.media.Schema;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.responses.ApiResponses;
import io.swagger.v3.oas.annotations.tags.Tag;
import org.springframework.http.ResponseEntity;

@Tag(
    name = "Orders",
    description = "Operações relacionadas aos pedidos."
)
public interface OrderControllerContract {

    @Operation(
        summary = "Identificar instância",
        description = "Retorna o identificador da instância do Order Service."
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
        summary = "Criar pedido",
        description = "Cria um pedido e inicia seu processamento assíncrono."
    )
    @ApiResponses({
        @ApiResponse(
            responseCode = "201",
            description = "Pedido criado e evento publicado com sucesso.",
            content = @Content(
                mediaType = "application/json",
                schema = @Schema(implementation = OrderResDTO.class)
            )
        ),
        @ApiResponse(
            responseCode = "400",
            description = "Dados da requisição inválidos.",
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
        ),
        @ApiResponse(
            responseCode = "503",
            description = "Não foi possível publicar o evento no Kafka.",
            content = @Content(
                mediaType = "application/json",
                schema = @Schema(implementation = ExceptionResponse.class)
            )
        )
    })
    ResponseEntity<OrderResDTO> createOrder(CreateOrderReqDTO request);
}