package io.github.ecommerce.payment_service.controllers.contracts;

import io.github.ecommerce.payment_service.dtos.req.ProcessPaymentReqDTO;
import io.github.ecommerce.payment_service.dtos.res.PaymentResDTO;
import io.github.ecommerce.payment_service.exceptions.ExceptionResponse;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.media.Content;
import io.swagger.v3.oas.annotations.media.Schema;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.responses.ApiResponses;
import io.swagger.v3.oas.annotations.tags.Tag;
import org.springframework.http.ResponseEntity;

@Tag(
    name = "Payments",
    description = "Operações relacionadas aos pagamentos."
)
public interface PaymentControllerContract {

    @Operation(
        summary = "Identificar instância",
        description = "Retorna o identificador da instância do Payment Service."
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
        summary = "Processar pagamento",
        description = "Registra o pagamento pendente de integração com o provedor de um pedido."
    )
    @ApiResponses({
        @ApiResponse(
            responseCode = "201",
            description = "Registro de pagamento criado ou recuperado; consulte o estado retornado.",
            content = @Content(
                mediaType = "application/json",
                schema = @Schema(implementation = PaymentResDTO.class)
            )
        ),
        @ApiResponse(
            responseCode = "400",
            description = "Dados do pagamento inválidos.",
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
    ResponseEntity<PaymentResDTO> processPayment(
        ProcessPaymentReqDTO request
    );
}