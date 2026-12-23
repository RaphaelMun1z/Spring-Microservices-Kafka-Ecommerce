package io.github.ecommerce.order_service.services;

import io.github.ecommerce.order_service.exceptions.models.ExternalServiceException;
import io.github.ecommerce.order_service.exceptions.models.NotFoundException;
import io.github.ecommerce.order_service.exceptions.models.BusinessException;
import io.github.ecommerce.order_service.entities.OrderItem;
import io.github.ecommerce.order_service.entities.SkuSnapshot;
import java.math.BigDecimal;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.Function;
import java.util.stream.Collectors;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.core.ParameterizedTypeReference;
import org.springframework.stereotype.Component;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientException;
import org.springframework.web.client.HttpClientErrorException;

@Component
public class ProductClient {
    private final RestClient client;

    public ProductClient(RestClient.Builder builder, @Value("${services.product.url}") String url) {
        client = builder.baseUrl(url).build();
    }

    public Map<String, Quote> quote(List<String> ids) {
        try {
            var result = client.post().uri("/internal/catalog/quote").body(ids)
                .retrieve().body(new ParameterizedTypeReference<List<Quote>>() {});
            if (result == null || result.stream().anyMatch(q -> q == null || q.id() == null ||
                q.id().isBlank() || q.id().length() > 100 ||
                q.name() == null || q.name().isBlank() || q.name().length() > 160 ||
                !"BRL".equals(q.currency()))) {
                throw new ExternalServiceException("Cotação inválida.");
            }
            result.forEach(q -> OrderItem.validatePrice(q.unitPrice()));
            var byId = result.stream().collect(Collectors.toMap(Quote::id, Function.identity()));
            if (!byId.keySet().equals(Set.copyOf(ids))) {
                throw new ExternalServiceException("Cotação incompleta.");
            }
            return byId;
        } catch (HttpClientErrorException.NotFound e) {
            throw new NotFoundException("Produto não encontrado ou inativo.");
        } catch (BusinessException e) {
            throw new ExternalServiceException("Cotação inválida.");
        } catch (RestClientException | IllegalStateException e) {
            throw new ExternalServiceException("Catálogo indisponível.");
        }
    }

    public record Quote(String id, String name, BigDecimal unitPrice, String currency, SkuSnapshot sku) {
        public Quote(String id, String name, BigDecimal unitPrice, String currency) {
            this(id, name, unitPrice, currency, null);
        }
    }
}
