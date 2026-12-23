package io.github.ecommerce.payment_service;

import io.github.ecommerce.payment_service.services.PaymentService;
import io.github.ecommerce.payment_service.messaging.events.SagaMessage;
import io.github.ecommerce.payment_service.messaging.events.SagaMessage.Type;
import io.github.ecommerce.payment_service.exceptions.models.BusinessException;
import io.github.ecommerce.payment_service.dtos.req.ProcessPaymentReqDTO;
import io.github.ecommerce.payment_service.enums.*;
import io.github.ecommerce.payment_service.exceptions.models.DuplicatedResourceException;
import java.math.BigDecimal;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.Executors;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import static org.junit.jupiter.api.Assertions.*;

@EnabledIfEnvironmentVariable(named = "RUN_POSTGRES_TESTS", matches = "true")
@SpringBootTest(properties = {
    "spring.datasource.url=${TEST_DATABASE_URL}",
    "spring.datasource.username=${TEST_DATABASE_USERNAME}",
    "spring.datasource.password=${TEST_DATABASE_PASSWORD}",
    "spring.kafka.listener.auto-startup=false"
})
class PostgresIntegrationTests {
    @Autowired PaymentService service;
    @Autowired org.springframework.jdbc.core.JdbcTemplate jdbc;

    @Test
    void sagaPreventsDirectCancellationAndLatePaymentCreation() {
        String order = UUID.randomUUID().toString();
        var command = SagaMessage.create(order, Type.REGISTER_PAYMENT, List.of(), BigDecimal.TEN, "PIX");
        service.consume(command);
        service.consume(command);
        assertEquals(PaymentStatusEnum.PENDING, service.findByOrderId(order).status());
        assertThrows(BusinessException.class, () -> service.cancel(order));
        var cancellation = SagaMessage.create(order, Type.CANCEL_PAYMENT, List.of(), BigDecimal.TEN, "PIX");
        service.consume(cancellation);
        service.consume(cancellation);
        service.consume(command);
        assertEquals(PaymentStatusEnum.CANCELLED, service.findByOrderId(order).status());

        String cancelled = UUID.randomUUID().toString();
        service.consume(SagaMessage.create(cancelled, Type.CANCEL_PAYMENT, List.of(), BigDecimal.TEN, "PIX"));
        service.consume(SagaMessage.create(cancelled, Type.REGISTER_PAYMENT, List.of(), BigDecimal.TEN, "PIX"));
        assertThrows(BusinessException.class, () ->
            service.processPayment(new ProcessPaymentReqDTO(cancelled, BigDecimal.TEN, PaymentMethodEnum.PIX)));
    }

    @Test
    void historicalCompletedPaymentBlocksCancellationWithoutInventingRefund() {
        String order = UUID.randomUUID().toString();
        service.processPayment(new ProcessPaymentReqDTO(order, BigDecimal.TEN, PaymentMethodEnum.PIX));
        jdbc.update("update payments set status = 'COMPLETED' where order_id = ?", order);
        assertThrows(BusinessException.class, () -> service.cancel(order));
        service.consume(SagaMessage.create(order, Type.CANCEL_PAYMENT, List.of(), BigDecimal.TEN, "PIX"));
        assertEquals(PaymentStatusEnum.COMPLETED, service.findByOrderId(order).status());
        assertEquals(1, jdbc.queryForObject(
            "select count(*) from saga_outbox where order_id = ? and message_type = 'COMPENSATION_BLOCKED'",
            Integer.class, order));
    }

    @Test
    void storesPendingPaymentAndRejectsConflictingReplay() {
        String orderId = UUID.randomUUID().toString();
        var request = new ProcessPaymentReqDTO(orderId, new BigDecimal("10.00"), PaymentMethodEnum.PIX);
        var first = service.processPayment(request);
        assertEquals(PaymentStatusEnum.PENDING, first.status());
        assertEquals(first.id(), service.processPayment(request).id());
        assertEquals(first.id(), service.findByOrderId(orderId).id());
        assertThrows(DuplicatedResourceException.class, () -> service.processPayment(
            new ProcessPaymentReqDTO(orderId, new BigDecimal("11.00"), PaymentMethodEnum.PIX)));
        assertEquals(PaymentStatusEnum.CANCELLED, service.cancel(orderId).status());
        assertEquals(PaymentStatusEnum.CANCELLED, service.cancel(orderId).status());
    }

    @Test
    void concurrentCreationReturnsSamePayment() throws Exception {
        var request = new ProcessPaymentReqDTO(UUID.randomUUID().toString(), BigDecimal.TEN, PaymentMethodEnum.PIX);
        try (var executor = Executors.newFixedThreadPool(2)) {
            var one = executor.submit(() -> service.processPayment(request));
            var two = executor.submit(() -> service.processPayment(request));
            assertEquals(one.get().id(), two.get().id());
        }
    }
}
