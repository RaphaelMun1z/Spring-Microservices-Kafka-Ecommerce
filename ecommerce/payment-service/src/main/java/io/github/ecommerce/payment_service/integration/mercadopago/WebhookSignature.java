package io.github.ecommerce.payment_service.integration.mercadopago;

import io.github.ecommerce.payment_service.exceptions.models.BadCredentialsException;
import org.springframework.stereotype.Component;

import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;
import java.nio.charset.StandardCharsets;
import java.security.GeneralSecurityException;
import java.security.MessageDigest;
import java.time.Duration;
import java.time.Instant;
import java.util.HexFormat;

@Component
public class WebhookSignature {
    private final MercadoPagoConfig config;

    public WebhookSignature(MercadoPagoConfig config) {
        this.config = config;
    }

    public void verify(String id, String requestId, String signature) {
        config.requireEnabled();
        if (!valid(id, requestId, signature, config.webhookSecret(), Instant.now()))
            throw new BadCredentialsException("Assinatura de webhook inválida.");
    }

    static boolean valid(String id, String requestId, String signature, String secret, Instant now) {
        if (!MercadoPagoOrder.validId(id) || requestId == null || !requestId.matches("[A-Za-z0-9_-]{1,128}") ||
            signature == null || signature.length() > 256 || secret == null || secret.isBlank()) return false;
        String ts = null;
        String v1 = null;
        for (String part : signature.split(",")) {
            String[] pair = part.strip().split("=", 2);
            if (pair.length != 2) return false;
            switch (pair[0].strip()) {
                case "ts" -> { if (ts != null) return false; ts = pair[1].strip(); }
                case "v1" -> { if (v1 != null) return false; v1 = pair[1].strip(); }
                default -> { }
            }
        }
        if (ts == null || !ts.matches("[0-9]{10}|[0-9]{13}") || v1 == null || !v1.matches("[0-9a-fA-F]{64}")) return false;
        try {
            Instant timestamp = ts.length() == 13 ? Instant.ofEpochMilli(Long.parseLong(ts)) : Instant.ofEpochSecond(Long.parseLong(ts));
            if (Duration.between(timestamp, now).abs().compareTo(Duration.ofMinutes(5)) > 0) return false;
            String manifest = "id:" + id + ";request-id:" + requestId + ";ts:" + ts + ";";
            Mac mac = Mac.getInstance("HmacSHA256");
            mac.init(new SecretKeySpec(secret.getBytes(StandardCharsets.UTF_8), "HmacSHA256"));
            return MessageDigest.isEqual(mac.doFinal(manifest.getBytes(StandardCharsets.UTF_8)), HexFormat.of().parseHex(v1));
        } catch (GeneralSecurityException | IllegalArgumentException e) {
            return false;
        }
    }
}
