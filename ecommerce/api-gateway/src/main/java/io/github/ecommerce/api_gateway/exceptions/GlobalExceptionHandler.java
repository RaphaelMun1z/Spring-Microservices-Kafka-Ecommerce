package io.github.ecommerce.api_gateway.exceptions;

import io.netty.handler.timeout.ReadTimeoutException;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.webflux.error.ErrorWebExceptionHandler;
import org.springframework.core.annotation.Order;
import org.springframework.http.HttpStatus;
import org.springframework.http.HttpStatusCode;
import org.springframework.http.MediaType;
import org.springframework.http.codec.ServerCodecConfigurer;
import org.springframework.stereotype.Component;
import org.springframework.web.ErrorResponse;
import org.springframework.web.reactive.function.server.ServerResponse;
import org.springframework.web.reactive.result.view.ViewResolver;
import org.springframework.web.server.ServerWebExchange;
import reactor.core.publisher.Mono;

import java.net.ConnectException;
import java.net.UnknownHostException;
import java.time.Instant;
import java.util.List;
import java.util.concurrent.TimeoutException;

@Component
@Order(-2)
public class GlobalExceptionHandler implements ErrorWebExceptionHandler {

    private static final Logger logger =
        LoggerFactory.getLogger(GlobalExceptionHandler.class);

    private final ServerResponse.Context responseContext;

    public GlobalExceptionHandler(ServerCodecConfigurer codecConfigurer) {
        this.responseContext = new ServerResponse.Context() {

            @Override
            public List<org.springframework.http.codec.HttpMessageWriter<?>>
            messageWriters() {
                return codecConfigurer.getWriters();
            }

            @Override
            public List<ViewResolver> viewResolvers() {
                return List.of();
            }
        };
    }

    @Override
    public Mono<Void> handle(
        ServerWebExchange exchange,
        Throwable ex
    ) {
        if (exchange.getResponse().isCommitted()) {
            return Mono.error(ex);
        }

        HttpStatusCode status = resolveStatus(ex);

        if (status.is5xxServerError()) {
            logger.error("Erro durante o processamento no API Gateway", ex);
        }

        ExceptionResponse response = new ExceptionResponse(
            Instant.now().toString(),
            List.of(resolveMessage(status)),
            "api-gateway"
        );

        return ServerResponse.status(status)
            .headers(headers -> {
                if (ex instanceof ErrorResponse errorResponse) {
                    headers.putAll(errorResponse.getHeaders());
                }

                headers.setContentType(MediaType.APPLICATION_JSON);
                headers.set("X-Content-Type-Options", "nosniff");
            })
            .bodyValue(response)
            .flatMap(serverResponse ->
                serverResponse.writeTo(exchange, responseContext)
            );
    }

    private HttpStatusCode resolveStatus(Throwable ex) {

        if (ex instanceof ErrorResponse errorResponse) {
            return errorResponse.getStatusCode();
        }

        Throwable cause = ex;

        while (cause != null) {

            if (cause instanceof TimeoutException ||
                cause instanceof ReadTimeoutException) {
                return HttpStatus.GATEWAY_TIMEOUT;
            }

            if (cause instanceof ConnectException ||
                cause instanceof UnknownHostException) {
                return HttpStatus.BAD_GATEWAY;
            }

            cause = cause.getCause();
        }

        return HttpStatus.INTERNAL_SERVER_ERROR;
    }

    private String resolveMessage(HttpStatusCode status) {
        return switch (status.value()) {
            case 400 -> "Requisição inválida.";
            case 401 -> "Autenticação necessária.";
            case 403 -> "Acesso negado.";
            case 404 -> "Recurso ou rota não encontrada.";
            case 405 -> "Método HTTP não permitido.";
            case 406 -> "Formato de resposta não suportado.";
            case 409 -> "Conflito durante a operação.";
            case 415 -> "Tipo de conteúdo não suportado.";
            case 429 -> "Limite de requisições excedido.";
            case 500 -> "Ocorreu um erro inesperado no servidor.";
            case 502 -> "Falha na comunicação com o microsserviço.";
            case 503 -> "Serviço temporariamente indisponível.";
            case 504 -> "Tempo limite de resposta do microsserviço excedido.";
            default -> "Não foi possível processar a requisição.";
        };
    }
}