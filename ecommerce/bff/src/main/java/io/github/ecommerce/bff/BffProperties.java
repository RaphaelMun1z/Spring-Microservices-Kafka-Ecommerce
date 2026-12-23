package io.github.ecommerce.bff;

import java.net.URI;
import java.util.List;
import java.util.Set;
import java.util.stream.Collectors;
import org.springframework.boot.context.properties.ConfigurationProperties;

@ConfigurationProperties("bff")
public record BffProperties(String publicUrl, String externalUiOrigin, String issuer,
                            String hydraPublicUrl, String hydraAdminUrl, String kratosPublicUrl, String kratosAdminUrl,
                            String gatewayUrl, String audience, String clientId, String clientSecret,
                            Set<String> additionalCustomerClientIds) {
    static final Set<String> CUSTOMER_SCOPES = Set.of("openid", "offline_access", "orders.read", "orders.write",
        "customers.read", "customers.write");

    public BffProperties {
        for (String url : List.of(publicUrl, externalUiOrigin, hydraPublicUrl, hydraAdminUrl, kratosPublicUrl, kratosAdminUrl, gatewayUrl)) {
            URI uri = URI.create(url);
            if (!Set.of("http", "https").contains(uri.getScheme()) || uri.getHost() == null ||
                uri.getUserInfo() != null || uri.getQuery() != null || uri.getFragment() != null ||
                !uri.getPath().isEmpty()) {
                throw new IllegalArgumentException("As URLs do BFF devem ser origins sem caminho ou barra final.");
            }
        }
        if (clientId.isBlank() || clientSecret.isBlank() || audience.isBlank()) {
            throw new IllegalArgumentException("Cliente confidencial e audience são obrigatórios.");
        }
        additionalCustomerClientIds = additionalCustomerClientIds == null ? Set.of() :
            additionalCustomerClientIds.stream().map(String::strip).filter(id -> !id.isEmpty())
                .collect(Collectors.toUnmodifiableSet());
    }

    boolean isCustomerClient(String id) {
        return clientId.equals(id) || additionalCustomerClientIds.contains(id);
    }

    @Override
    public String toString() {
        return "BffProperties[clientId=" + clientId + "]";
    }
}
