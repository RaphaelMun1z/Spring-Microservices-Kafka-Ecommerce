package io.github.ecommerce.order_service;

import io.github.ecommerce.order_service.services.CustomerClient;
import io.github.ecommerce.order_service.services.ProductClient;
import io.github.ecommerce.order_service.exceptions.models.BusinessException;
import io.github.ecommerce.order_service.exceptions.models.ExternalServiceException;
import io.github.ecommerce.order_service.exceptions.models.NotFoundException;
import java.math.BigDecimal;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.boot.autoconfigure.AutoConfigurations;
import org.springframework.boot.restclient.autoconfigure.RestClientAutoConfiguration;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;
import org.springframework.http.HttpMethod;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.test.web.client.MockRestServiceServer;
import org.springframework.web.client.RestClient;
import static org.junit.jupiter.api.Assertions.*;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.*;
import static org.springframework.test.web.client.response.MockRestResponseCreators.*;

class CheckoutClientTests {
    @Test
    void bootProvidesBothHttpClients() {
        new ApplicationContextRunner()
            .withConfiguration(AutoConfigurations.of(RestClientAutoConfiguration.class))
            .withUserConfiguration(ProductClient.class, CustomerClient.class)
            .withPropertyValues("services.product.url=http://product", "services.customer.url=http://customer")
            .run(context -> {
                assertNotNull(context.getBean(ProductClient.class));
                assertNotNull(context.getBean(CustomerClient.class));
            });
    }

    @Test
    void productClientValidatesCompleteOfficialQuoteAndMapsFailures() {
        var builder = RestClient.builder();
        var server = MockRestServiceServer.bindTo(builder).build();
        var client = new ProductClient(builder, "http://product");
        server.expect(requestTo("http://product/internal/catalog/quote")).andExpect(method(HttpMethod.POST))
            .andExpect(content().json("[\"p\"]"))
            .andRespond(withSuccess("""
                [{"id":"p","name":"Produto","unitPrice":12.34,"currency":"BRL"}]
                """, MediaType.APPLICATION_JSON));
        assertEquals(new BigDecimal("12.34"), client.quote(List.of("p")).get("p").unitPrice());
        server.verify();

        server.reset();
        server.expect(requestTo("http://product/internal/catalog/quote"))
            .andRespond(withSuccess("[]", MediaType.APPLICATION_JSON));
        assertThrows(ExternalServiceException.class, () -> client.quote(List.of("p")));
        server.verify();

        for (String invalidPrice : List.of("0", "-1.00", "12.345", "1000000000000.00")) {
            server.reset();
            server.expect(requestTo("http://product/internal/catalog/quote"))
                .andRespond(withSuccess("""
                    [{"id":"p","name":"Produto","unitPrice":%s,"currency":"BRL"}]
                    """.formatted(invalidPrice), MediaType.APPLICATION_JSON));
            assertThrows(ExternalServiceException.class, () -> client.quote(List.of("p")));
            server.verify();
        }

        server.reset();
        server.expect(requestTo("http://product/internal/catalog/quote")).andRespond(withStatus(HttpStatus.NOT_FOUND));
        assertThrows(NotFoundException.class, () -> client.quote(List.of("p")));
        server.verify();
    }

    @Test
    void customerClientForwardsIdentityAndChecksPurpose() {
        var builder = RestClient.builder();
        var server = MockRestServiceServer.bindTo(builder).build();
        var client = new CustomerClient(builder, "http://customer");
        UUID id = UUID.randomUUID();
        String url = "http://customer/api/customers/me/addresses/" + id;
        String response = """
            {"id":"%s","label":"Casa","purpose":"BOTH","recipient":"Cliente",
            "street":"Rua","number":"12","city":"Cidade","region":"SP","postalCode":"01000-000",
            "countryCode":"BR","updatedAt":"2026-12-19T00:00:00Z"}
            """.formatted(id);
        server.expect(requestTo(url)).andExpect(method(HttpMethod.GET))
            .andExpect(header("Authorization", "Bearer fixture-token"))
            .andRespond(withSuccess(response, MediaType.APPLICATION_JSON));
        assertEquals("12", client.address(id, "SHIPPING", "fixture-token").number());
        server.verify();

        server.reset();
        server.expect(requestTo(url)).andRespond(withSuccess(response.replace("BOTH", "BILLING"), MediaType.APPLICATION_JSON));
        assertThrows(BusinessException.class, () -> client.address(id, "SHIPPING", "fixture-token"));
        server.verify();

        for (String outdated : List.of(response.replace("\"countryCode\":\"BR\"", "\"countryCode\":\"US\""),
            response.replace("\"postalCode\":\"01000-000\"", "\"postalCode\":\"12345\""))) {
            server.reset();
            server.expect(requestTo(url)).andRespond(withSuccess(outdated, MediaType.APPLICATION_JSON));
            assertThrows(BusinessException.class, () -> client.address(id, "SHIPPING", "fixture-token"));
            server.verify();
        }

        for (String invalid : List.of(response.replace("\"street\":\"Rua\"", "\"street\":null"),
            response.replace("\"countryCode\":\"BR\"", "\"countryCode\":\"BRA\""),
            response.replace("\"purpose\":\"BOTH\"", "\"purpose\":\"UNKNOWN\""))) {
            server.reset();
            server.expect(requestTo(url)).andRespond(withSuccess(invalid, MediaType.APPLICATION_JSON));
            assertThrows(ExternalServiceException.class, () -> client.address(id, "SHIPPING", "fixture-token"));
            server.verify();
        }

        server.reset();
        server.expect(requestTo(url)).andRespond(withStatus(HttpStatus.NOT_FOUND));
        assertThrows(NotFoundException.class, () -> client.address(id, "SHIPPING", "fixture-token"));
        server.verify();

        server.reset();
        server.expect(requestTo(url)).andRespond(withStatus(HttpStatus.FORBIDDEN));
        assertThrows(AccessDeniedException.class, () -> client.address(id, "SHIPPING", "fixture-token"));
        server.verify();
    }
}
