package io.github.ecommerce.payment_service.dtos.req;

import jakarta.validation.constraints.*;

/** Card token is supplied by MercadoPago.js and is used only for this request. */
public record StartCheckoutReqDTO(
    @NotBlank @Email @Size(max = 254) String email,
    @Size(max = 40) @Pattern(regexp = "[a-zA-Z0-9_]+") String paymentMethodId,
    @Size(min = 32, max = 33) @Pattern(regexp = "[a-zA-Z0-9_-]+") String cardToken,
    @Min(1) @Max(36) Integer installments,
    @Pattern(regexp = "BR-(AC|AL|AP|AM|BA|CE|DF|ES|GO|MA|MT|MS|MG|PA|PB|PR|PE|PI|RJ|RN|RS|RO|RR|SC|SP|SE|TO)") String state
) {
    @Override
    public String toString() {
        return "StartCheckoutReqDTO[redacted]";
    }
}
