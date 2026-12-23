package io.github.ecommerce.order_service.services;

import io.github.ecommerce.order_service.entities.AddressSnapshot;
import io.github.ecommerce.order_service.exceptions.models.BusinessException;
import io.github.ecommerce.order_service.exceptions.models.ExternalServiceException;
import io.github.ecommerce.order_service.exceptions.models.NotFoundException;
import java.util.UUID;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientException;
import org.springframework.web.client.HttpClientErrorException;

@Component
public class CustomerClient {
    private final RestClient client;

    public CustomerClient(RestClient.Builder builder, @Value("${services.customer.url}") String url) {
        client = builder.baseUrl(url).build();
    }

    public AddressSnapshot address(UUID id, String purpose, String token) {
        try {
            var address = client.get().uri("/api/customers/me/addresses/{id}", id)
                .headers(headers -> headers.setBearerAuth(token)).retrieve().body(Address.class);
            if (address == null || !id.equals(address.id()) || !validAddress(address)) {
                throw new ExternalServiceException("Resposta de endereço inválida.");
            }
            if (!purpose.equals(address.purpose()) && !"BOTH".equals(address.purpose())) {
                throw new BusinessException("Endereço incompatível com a finalidade solicitada.");
            }
            if (!"BR".equals(address.countryCode()) || !address.postalCode().matches("[0-9]{5}-?[0-9]{3}") ||
                !address.region().matches("AC|AL|AP|AM|BA|CE|DF|ES|GO|MA|MT|MS|MG|PA|PB|PR|PE|PI|RJ|RN|RS|RO|RR|SC|SP|SE|TO")) {
                throw new BusinessException("Atualize o endereço para uma UF e um CEP válidos no Brasil.");
            }
            return new AddressSnapshot(address.id(), address.recipient(), address.street(), address.number(),
                address.complement(), address.district(), address.city(), address.region(),
                address.postalCode(), address.countryCode());
        } catch (HttpClientErrorException.NotFound e) {
            throw new NotFoundException("Endereço não encontrado ou inativo.");
        } catch (HttpClientErrorException.Unauthorized | HttpClientErrorException.Forbidden e) {
            throw new org.springframework.security.access.AccessDeniedException("Sem permissão para consultar endereço.");
        } catch (RestClientException e) {
            throw new ExternalServiceException("Customer Service indisponível.");
        }
    }

    private boolean validAddress(Address address) {
        return ("SHIPPING".equals(address.purpose()) || "BILLING".equals(address.purpose()) || "BOTH".equals(address.purpose())) &&
            required(address.recipient(), 160) && required(address.street(), 200) && required(address.number(), 40) &&
            optional(address.complement(), 160) && optional(address.district(), 120) &&
            required(address.city(), 120) && required(address.region(), 120) && required(address.postalCode(), 24) &&
            address.countryCode() != null && address.countryCode().matches("[A-Z]{2}");
    }

    private boolean required(String value, int maxLength) {
        return value != null && !value.isBlank() && value.length() <= maxLength;
    }

    private boolean optional(String value, int maxLength) {
        return value == null || value.length() <= maxLength;
    }

    record Address(UUID id, String label, String purpose, String recipient, String street, String number,
        String complement, String district, String city, String region, String postalCode, String countryCode,
        java.time.Instant updatedAt) {}
}
