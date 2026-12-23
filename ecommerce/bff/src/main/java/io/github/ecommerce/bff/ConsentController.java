package io.github.ecommerce.bff;

import jakarta.servlet.http.HttpServletRequest;
import java.net.URI;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientException;
import org.springframework.web.client.RestClientResponseException;
import org.springframework.web.server.ResponseStatusException;
import tools.jackson.databind.JsonNode;

@RestController
class ConsentController {
    private final BffProperties config;
    private final RestClient http;
    private final ProviderSession providerSession;

    ConsentController(BffProperties config, RestClient http, ProviderSession providerSession) {
        this.config = config;
        this.http = http;
        this.providerSession = providerSession;
    }

    record Consent(String clientId, List<String> scopes) {}
    record Decision(String consentChallenge, boolean accept) {}
    record Redirect(String redirectUrl) {}
    private record ValidatedConsent(JsonNode consent, ProviderSession.Binding binding, String clientId) {}

    @GetMapping("/bff/consent")
    Consent consent(@RequestParam("consent_challenge") String challenge, HttpServletRequest request) {
        var validated = validate(challenge, request);
        return new Consent(validated.clientId(), values(validated.consent().path("requested_scope")));
    }

    @PostMapping("/bff/consent")
    Redirect decide(@RequestBody Decision decision, HttpServletRequest request) {
        var validated = validate(decision.consentChallenge(), request);
        var consent = validated.consent();
        var body = decision.accept() ? Map.of(
            "grant_scope", values(consent.path("requested_scope")),
            "grant_access_token_audience", values(consent.path("requested_access_token_audience")),
            "remember", false) : Map.of("error", "access_denied", "error_description", "Consentimento recusado");
        try {
            JsonNode result = http.put().uri(config.hydraAdminUrl() + "/admin/oauth2/auth/requests/consent/" +
                (decision.accept() ? "accept" : "reject") + "?consent_challenge={challenge}", decision.consentChallenge())
                .body(body).retrieve().body(JsonNode.class);
            if (result == null) {
                throw new ResponseStatusException(HttpStatus.BAD_GATEWAY, "Resposta Hydra inválida");
            }
            URI redirect;
            try {
                redirect = URI.create(result.path("redirect_to").asString(""));
            } catch (IllegalArgumentException ex) {
                throw new ResponseStatusException(HttpStatus.BAD_GATEWAY, "Redirecionamento Hydra inválido");
            }
            URI issuer = URI.create(config.issuer());
            if (!issuer.getScheme().equals(redirect.getScheme()) || !issuer.getAuthority().equals(redirect.getAuthority()) ||
                !"/oauth2/auth".equals(redirect.getPath())) {
                throw new ResponseStatusException(HttpStatus.BAD_GATEWAY, "Redirecionamento Hydra inválido");
            }
            if (decision.accept()) {
                if (!validated.binding().equals(providerSession.current(request))) {
                    throw new ResponseStatusException(HttpStatus.FORBIDDEN);
                }
                if (config.clientId().equals(validated.clientId())) {
                    providerSession.stageConsent(request, validated.binding());
                }
            }
            return new Redirect(redirect.toString());
        } catch (RestClientException ex) {
            throw new ResponseStatusException(HttpStatus.BAD_GATEWAY, "Falha ao concluir consentimento");
        }
    }

    private ValidatedConsent validate(String challenge, HttpServletRequest request) {
        if (challenge == null || challenge.isBlank() || challenge.length() > 4096) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Desafio de consentimento inválido");
        }
        var binding = providerSession.current(request);
        JsonNode consent;
        try {
            consent = http.get().uri(config.hydraAdminUrl() +
                "/admin/oauth2/auth/requests/consent?consent_challenge={challenge}", challenge)
                .retrieve().body(JsonNode.class);
        } catch (RestClientResponseException ex) {
            if (ex.getStatusCode().is4xxClientError()) {
                throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Desafio Hydra inválido");
            }
            throw new ResponseStatusException(HttpStatus.BAD_GATEWAY, "Hydra indisponível");
        } catch (RestClientException ex) {
            throw new ResponseStatusException(HttpStatus.BAD_GATEWAY, "Hydra indisponível");
        }
        if (consent == null) {
            throw new ResponseStatusException(HttpStatus.BAD_GATEWAY, "Resposta Hydra inválida");
        }
        if (!binding.subject().equals(consent.path("subject").asString())) {
            throw new ResponseStatusException(HttpStatus.FORBIDDEN, "Identidade verificada obrigatória");
        }
        String clientId = consent.path("client").path("client_id").asString("");
        if (!config.isCustomerClient(clientId) ||
            !BffProperties.CUSTOMER_SCOPES.containsAll(values(consent.path("requested_scope"))) ||
            !List.of(config.audience()).equals(values(consent.path("requested_access_token_audience")))) {
            throw new ResponseStatusException(HttpStatus.FORBIDDEN, "Consentimento não autorizado");
        }
        return new ValidatedConsent(consent, binding, clientId);
    }

    private List<String> values(JsonNode array) {
        if (!array.isArray()) {
            throw new ResponseStatusException(HttpStatus.BAD_GATEWAY, "Resposta Hydra inválida");
        }
        List<String> result = new ArrayList<>();
        array.forEach(value -> result.add(value.asString()));
        return result;
    }
}
