package io.github.ecommerce.order_service.exceptions;

import io.github.ecommerce.order_service.exceptions.models.*;
import jakarta.validation.ConstraintViolationException;
import org.springframework.dao.DataIntegrityViolationException;
import org.jspecify.annotations.NonNull;
import org.jspecify.annotations.Nullable;
import org.springframework.http.*;
import org.springframework.web.bind.MethodArgumentNotValidException;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;
import org.springframework.web.context.request.WebRequest;
import org.springframework.web.servlet.mvc.method.annotation.ResponseEntityExceptionHandler;

import java.time.Instant;
import java.util.List;

@RestControllerAdvice
public class GlobalExceptionHandler extends ResponseEntityExceptionHandler {

    @ExceptionHandler(BusinessException.class)
    public ResponseEntity<ExceptionResponse> handleBusinessException(
        BusinessException ex,
        WebRequest request
    ) {
        return buildResponse(
            HttpStatus.BAD_REQUEST,
            ex.getMessage(),
            request
        );
    }

    @ExceptionHandler(NotFoundException.class)
    public ResponseEntity<ExceptionResponse> handleNotFoundException(
        NotFoundException ex,
        WebRequest request
    ) {
        return buildResponse(
            HttpStatus.NOT_FOUND,
            ex.getMessage(),
            request
        );
    }

    @ExceptionHandler(DuplicatedResourceException.class)
    public ResponseEntity<ExceptionResponse> handleDuplicatedResourceException(
        DuplicatedResourceException ex,
        WebRequest request
    ) {
        return buildResponse(
            HttpStatus.CONFLICT,
            ex.getMessage(),
            request
        );
    }

    @ExceptionHandler(DataIntegrityViolationException.class)
    public ResponseEntity<ExceptionResponse> handleIntegrityConflict(
        DataIntegrityViolationException ex, WebRequest request
    ) {
        return buildResponse(HttpStatus.CONFLICT, "Operação conflita com uma restrição de dados.", request);
    }

    @ExceptionHandler(ExternalServiceException.class)
    public ResponseEntity<ExceptionResponse> handleExternalServiceException(
        ExternalServiceException ex,
        WebRequest request
    ) {
        logger.error("Falha na comunicação com serviço externo", ex);

        return buildResponse(
            HttpStatus.SERVICE_UNAVAILABLE,
            "Serviço externo temporariamente indisponível.",
            request
        );
    }

    @ExceptionHandler(org.springframework.security.access.AccessDeniedException.class)
    public ResponseEntity<ExceptionResponse> handleAccessDenied(
        org.springframework.security.access.AccessDeniedException ex, WebRequest request
    ) {
        return buildResponse(HttpStatus.FORBIDDEN, "Acesso negado.", request);
    }

    @ExceptionHandler(BadCredentialsException.class)
    public ResponseEntity<ExceptionResponse> handleBadCredentialsException(
        BadCredentialsException ex,
        WebRequest request
    ) {
        return buildResponse(
            HttpStatus.UNAUTHORIZED,
            "Credenciais inválidas.",
            request
        );
    }

    @ExceptionHandler(InvalidJwtAuthenticationException.class)
    public ResponseEntity<ExceptionResponse> handleInvalidJwtAuthenticationException(
        InvalidJwtAuthenticationException ex,
        WebRequest request
    ) {
        return buildResponse(
            HttpStatus.UNAUTHORIZED,
            "Token de autenticação inválido ou expirado.",
            request
        );
    }

    @ExceptionHandler(IllegalArgumentException.class)
    public ResponseEntity<ExceptionResponse> handleIllegalArgumentException(
        IllegalArgumentException ex,
        WebRequest request
    ) {
        return buildResponse(
            HttpStatus.BAD_REQUEST,
            "Argumento inválido.",
            request
        );
    }

    @ExceptionHandler(ConstraintViolationException.class)
    public ResponseEntity<ExceptionResponse> handleConstraintViolationException(
        ConstraintViolationException ex,
        WebRequest request
    ) {
        List<String> messages = ex.getConstraintViolations()
            .stream()
            .map(violation ->
                violation.getPropertyPath() + ": " +
                    violation.getMessage()
            )
            .toList();

        return buildResponse(
            HttpStatus.BAD_REQUEST,
            messages,
            request
        );
    }

    @Override
    protected ResponseEntity<Object> handleMethodArgumentNotValid(
        MethodArgumentNotValidException ex,
        @NonNull HttpHeaders headers,
        @NonNull HttpStatusCode status,
        @NonNull WebRequest request
    ) {
        List<String> messages = ex.getBindingResult()
            .getAllErrors()
            .stream()
            .map(error -> {
                if (error instanceof org.springframework.validation.FieldError fieldError) {
                    return fieldError.getField() + ": " +
                        fieldError.getDefaultMessage();
                }

                return error.getDefaultMessage() != null
                    ? error.getDefaultMessage()
                    : "Valor inválido.";
            })
            .toList();

        ExceptionResponse response = createResponse(
            messages,
            request
        );

        return handleExceptionInternal(
            ex,
            response,
            headers,
            status,
            request
        );
    }

    @Override
    protected ResponseEntity<Object> handleExceptionInternal(
        @NonNull Exception ex,
        @Nullable Object body,
        @NonNull HttpHeaders headers,
        @NonNull HttpStatusCode status,
        @NonNull WebRequest request
    ) {
        ExceptionResponse response;

        if (body instanceof ExceptionResponse exceptionResponse) {
            response = exceptionResponse;
        } else {
            String message = resolveMessage(ex, body, status);

            response = createResponse(
                List.of(message),
                request
            );
        }

        if (status.is5xxServerError()) {
            logger.error("Erro interno durante o processamento HTTP", ex);
        }

        return super.handleExceptionInternal(
            ex,
            response,
            headers,
            status,
            request
        );
    }

    @ExceptionHandler(Exception.class)
    public ResponseEntity<ExceptionResponse> handleAllExceptions(
        Exception ex,
        WebRequest request
    ) {
        logger.error("Ocorreu uma exceção não tratada", ex);

        return buildResponse(
            HttpStatus.INTERNAL_SERVER_ERROR,
            "Ocorreu um erro inesperado no servidor.",
            request
        );
    }

    private ResponseEntity<ExceptionResponse> buildResponse(
        HttpStatusCode status,
        String message,
        WebRequest request
    ) {
        return buildResponse(
            status,
            List.of(message != null ? message : "Erro na operação."),
            request
        );
    }

    private ResponseEntity<ExceptionResponse> buildResponse(
        HttpStatusCode status,
        List<String> messages,
        WebRequest request
    ) {
        return ResponseEntity.status(status)
            .body(createResponse(messages, request));
    }

    private ExceptionResponse createResponse(
        List<String> messages,
        WebRequest request
    ) {
        return new ExceptionResponse(
            Instant.now().toString(),
            messages,
            request.getDescription(false)
        );
    }

    private String resolveMessage(
        Exception ex,
        @Nullable Object body,
        HttpStatusCode status
    ) {
        if (status.is5xxServerError()) {
            return "Ocorreu um erro inesperado no servidor.";
        }

        if (ex instanceof org.springframework.web.method.annotation.MethodArgumentTypeMismatchException mismatch) {
            return "Valor inválido para o parâmetro '" +
                mismatch.getName() + "'.";
        }

        if (body instanceof ProblemDetail problemDetail &&
            problemDetail.getDetail() != null) {
            return problemDetail.getDetail();
        }

        return switch (status.value()) {
            case 400 -> "Requisição inválida.";
            case 401 -> "Autenticação necessária.";
            case 403 -> "Acesso negado.";
            case 404 -> "Recurso não encontrado.";
            case 405 -> "Método HTTP não permitido.";
            case 406 -> "Formato de resposta não suportado.";
            case 409 -> "Conflito durante a operação.";
            case 415 -> "Tipo de conteúdo não suportado.";
            default -> "Não foi possível processar a requisição.";
        };
    }
}