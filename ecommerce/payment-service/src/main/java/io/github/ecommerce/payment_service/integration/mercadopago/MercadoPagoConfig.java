package io.github.ecommerce.payment_service.integration.mercadopago;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.core.env.Environment;
import org.springframework.core.env.Profiles;
import org.springframework.stereotype.Component;
import io.github.ecommerce.payment_service.exceptions.models.ExternalServiceException;

@Component
public class MercadoPagoConfig {
    private final String mode;
    private final String accessToken;
    private final String webhookSecret;
    private final String sellerId;

    public MercadoPagoConfig(
        @Value("${MERCADO_PAGO_MODE:disabled}") String mode,
        @Value("${MERCADO_PAGO_TEST_ACCESS_TOKEN:}") String testToken,
        @Value("${MERCADO_PAGO_TEST_WEBHOOK_SECRET:}") String testSecret,
        @Value("${MERCADO_PAGO_TEST_SELLER_ID:}") String testSeller,
        @Value("${MERCADO_PAGO_PRODUCTION_ACCESS_TOKEN:}") String productionToken,
        @Value("${MERCADO_PAGO_PRODUCTION_WEBHOOK_SECRET:}") String productionSecret,
        @Value("${MERCADO_PAGO_PRODUCTION_SELLER_ID:}") String productionSeller,
        Environment environment) {
        this.mode = mode;
        switch (mode) {
            case "disabled" -> {
                accessToken = webhookSecret = sellerId = "";
            }
            case "test" -> {
                accessToken = testToken;
                webhookSecret = testSecret;
                sellerId = testSeller;
            }
            case "production" -> {
                accessToken = productionToken;
                webhookSecret = productionSecret;
                sellerId = productionSeller;
            }
            default -> throw new IllegalArgumentException("MERCADO_PAGO_MODE inválido.");
        }
        if (enabled() && (accessToken.isBlank() || webhookSecret.isBlank() || !sellerId.matches("[0-9]{1,30}") ||
            environment.acceptsProfiles(Profiles.of("local")))) {
            throw new IllegalArgumentException("Mercado Pago exige credenciais do ambiente e perfil protegido.");
        }
    }

    public boolean enabled() { return !mode.equals("disabled"); }
    public String mode() { return mode; }
    String accessToken() { return accessToken; }
    String webhookSecret() { return webhookSecret; }
    String sellerId() { return sellerId; }

    public void requireEnabled() {
        if (!enabled()) throw new ExternalServiceException("Mercado Pago indisponível.");
    }

    public void requireEnvironment(String environment) {
        requireEnabled();
        if (!mode.equals(environment)) throw new ExternalServiceException("Ambiente do pagamento divergente.");
    }
}
