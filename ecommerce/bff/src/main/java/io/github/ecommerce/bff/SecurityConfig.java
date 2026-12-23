package io.github.ecommerce.bff;

import jakarta.servlet.DispatcherType;
import java.net.http.HttpClient;
import java.time.Duration;
import java.util.List;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.boot.web.servlet.ServletListenerRegistrationBean;
import org.springframework.http.HttpMethod;
import org.springframework.http.HttpStatus;
import org.springframework.http.client.JdkClientHttpRequestFactory;
import org.springframework.http.client.observation.ClientRequestObservationContext;
import org.springframework.http.client.observation.DefaultClientRequestObservationConvention;
import org.springframework.http.server.observation.DefaultServerRequestObservationConvention;
import org.springframework.http.server.observation.ServerRequestObservationContext;
import io.micrometer.common.KeyValues;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.oauth2.client.OAuth2AuthorizedClientManager;
import org.springframework.security.oauth2.client.OAuth2AuthorizedClientProviderBuilder;
import org.springframework.security.oauth2.client.registration.ClientRegistration;
import org.springframework.security.oauth2.client.registration.ClientRegistrationRepository;
import org.springframework.security.oauth2.client.registration.InMemoryClientRegistrationRepository;
import org.springframework.security.oauth2.client.web.DefaultOAuth2AuthorizationRequestResolver;
import org.springframework.security.oauth2.client.web.DefaultOAuth2AuthorizedClientManager;
import org.springframework.security.oauth2.client.web.HttpSessionOAuth2AuthorizedClientRepository;
import org.springframework.security.oauth2.client.web.OAuth2AuthorizedClientRepository;
import org.springframework.security.oauth2.core.AuthorizationGrantType;
import org.springframework.security.oauth2.core.ClientAuthenticationMethod;
import org.springframework.security.oauth2.core.oidc.user.OidcUser;
import org.springframework.security.web.SecurityFilterChain;
import org.springframework.security.web.authentication.HttpStatusEntryPoint;
import org.springframework.security.web.authentication.AuthenticationSuccessHandler;
import org.springframework.security.web.authentication.SimpleUrlAuthenticationSuccessHandler;
import org.springframework.security.web.authentication.logout.SecurityContextLogoutHandler;
import org.springframework.security.web.savedrequest.NullRequestCache;
import org.springframework.web.client.RestClient;
import org.springframework.web.cors.CorsConfiguration;
import org.springframework.web.cors.UrlBasedCorsConfigurationSource;
import org.springframework.web.util.HttpSessionMutexListener;
import org.springframework.web.util.WebUtils;
import org.springframework.web.server.ResponseStatusException;

@Configuration
class SecurityConfig {
    @Bean
    ServletListenerRegistrationBean<HttpSessionMutexListener> sessionMutex() {
        return new ServletListenerRegistrationBean<>(new HttpSessionMutexListener());
    }

    @Bean
    ClientRegistrationRepository registrations(BffProperties config) {
        var registration = ClientRegistration.withRegistrationId("ecommerce")
            .clientId(config.clientId()).clientSecret(config.clientSecret())
            .clientAuthenticationMethod(ClientAuthenticationMethod.CLIENT_SECRET_BASIC)
            .authorizationGrantType(AuthorizationGrantType.AUTHORIZATION_CODE)
            .redirectUri(config.publicUrl() + "/login/oauth2/code/ecommerce")
            .scope(BffProperties.CUSTOMER_SCOPES)
            .authorizationUri(config.issuer() + "oauth2/auth")
            .tokenUri(config.hydraPublicUrl() + "/oauth2/token")
            .jwkSetUri(config.hydraPublicUrl() + "/.well-known/jwks.json")
            .issuerUri(config.issuer())
            .clientSettings(ClientRegistration.ClientSettings.builder().requireProofKey(true).build())
            .clientName("Ecommerce").build();
        return new InMemoryClientRegistrationRepository(registration);
    }

    @Bean
    OAuth2AuthorizedClientRepository authorizedClients() {
        return new HttpSessionOAuth2AuthorizedClientRepository();
    }

    @Bean
    OAuth2AuthorizedClientManager authorizedClientManager(ClientRegistrationRepository registrations,
                                                         OAuth2AuthorizedClientRepository clients) {
        var manager = new DefaultOAuth2AuthorizedClientManager(registrations, clients);
        manager.setAuthorizedClientProvider(OAuth2AuthorizedClientProviderBuilder.builder()
            .authorizationCode().refreshToken().build());
        return manager;
    }

    @Bean
    RestClient restClient(RestClient.Builder builder) {
        var factory = new JdkClientHttpRequestFactory(HttpClient.newBuilder()
            .connectTimeout(Duration.ofSeconds(3)).followRedirects(HttpClient.Redirect.NEVER).build());
        factory.setReadTimeout(Duration.ofSeconds(15));
        return builder.requestFactory(factory).observationConvention(new DefaultClientRequestObservationConvention() {
            @Override
            public KeyValues getHighCardinalityKeyValues(ClientRequestObservationContext context) {
                return KeyValues.empty();
            }
        }).build();
    }

    @Bean
    DefaultServerRequestObservationConvention bffObservationConvention() {
        return new DefaultServerRequestObservationConvention() {
            @Override
            public KeyValues getHighCardinalityKeyValues(ServerRequestObservationContext context) {
                return KeyValues.empty();
            }
        };
    }

    @Bean
    AuthenticationSuccessHandler loginSuccessHandler(BffProperties config, ProviderSession providerSession,
                                                     TokenRevocation tokenRevocation) {
        var redirect = new SimpleUrlAuthenticationSuccessHandler(config.externalUiOrigin() + "/");
        redirect.setAlwaysUseDefaultTargetUrl(true);
        var clear = new SecurityContextLogoutHandler();
        return (request, response, authentication) -> {
            var session = request.getSession(false);
            if (session == null) {
                clear.logout(request, response, authentication);
                response.sendError(HttpStatus.UNAUTHORIZED.value());
                return;
            }
            synchronized (WebUtils.getSessionMutex(session)) {
                int failureStatus = HttpStatus.UNAUTHORIZED.value();
                try {
                    if (authentication.getPrincipal() instanceof OidcUser user && providerSession.completeLogin(request, user)) {
                        redirect.onAuthenticationSuccess(request, response, authentication);
                        return;
                    }
                } catch (ResponseStatusException ex) {
                    failureStatus = ex.getStatusCode().value();
                }
                try {
                    tokenRevocation.revokeAuthorizedClient(request, response, authentication);
                } finally {
                    clear.logout(request, response, authentication);
                }
                response.sendError(failureStatus);
            }
        };
    }

    @Bean
    SecurityFilterChain security(HttpSecurity http, BffProperties config,
                                 ClientRegistrationRepository registrations, OAuth2AuthorizedClientRepository clients,
                                 TokenRevocation tokenRevocation, AuthenticationSuccessHandler loginSuccessHandler) throws Exception {
        var resolver = new DefaultOAuth2AuthorizationRequestResolver(registrations, "/oauth2/authorization");
        resolver.setAuthorizationRequestCustomizer(builder -> builder.additionalParameters(parameters ->
            parameters.put("audience", config.audience())));
        var cors = new CorsConfiguration();
        cors.setAllowedOrigins(List.of(config.externalUiOrigin()));
        cors.setAllowCredentials(true);
        cors.setAllowedMethods(List.of("GET", "POST", "PUT", "OPTIONS"));
        cors.setAllowedHeaders(List.of("Accept", "Content-Type", "X-CSRF-TOKEN", "Idempotency-Key"));
        var source = new UrlBasedCorsConfigurationSource();
        source.registerCorsConfiguration("/**", cors);

        return http.cors(c -> c.configurationSource(source))
            .authorizeHttpRequests(auth -> auth
                .dispatcherTypeMatchers(DispatcherType.ERROR).permitAll()
                .requestMatchers("/actuator/health", "/actuator/health/liveness", "/actuator/health/readiness",
                    "/bff/session", "/bff/consent", "/oauth2/authorization/ecommerce", "/login/oauth2/code/ecommerce").permitAll()
                .requestMatchers("/api/product-families/admin/**", "/api/orders/admin/**").denyAll()
                .requestMatchers(HttpMethod.GET, "/api/products", "/api/products/*", "/api/categories", "/api/inventory/availability/*",
                    "/api/product-families", "/api/product-families/*", "/api/product-families/*/variants").permitAll()
                .requestMatchers("/api/orders", "/api/orders/*", "/api/orders/*/cancel").authenticated()
                .requestMatchers("/api/payments/orders/*/checkout").authenticated()
                .requestMatchers("/api/customers/me", "/api/customers/me/addresses",
                    "/api/customers/me/addresses/*", "/api/customers/me/addresses/*/archive").authenticated()
                .anyRequest().denyAll())
            .requestCache(cache -> cache.requestCache(new NullRequestCache()))
            .exceptionHandling(errors -> errors.authenticationEntryPoint(new HttpStatusEntryPoint(HttpStatus.UNAUTHORIZED)))
            .oauth2Login(login -> login.authorizationEndpoint(endpoint -> endpoint.authorizationRequestResolver(resolver))
                .authorizedClientRepository(clients)
                .successHandler(loginSuccessHandler)
                .failureHandler((request, response, failure) -> response.sendError(401)))
            .logout(logout -> logout.logoutUrl("/bff/logout")
                .addLogoutHandler(tokenRevocation)
                .logoutSuccessHandler((request, response, authentication) -> response.setStatus(
                    request.getAttribute(TokenRevocation.LOGOUT_INCOMPLETE) == null ? 204 : 502)))
            .build();
    }
}
