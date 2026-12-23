package io.github.ecommerce.payment_service.integration.mercadopago;

import io.github.ecommerce.payment_service.dtos.req.StartCheckoutReqDTO;
import io.github.ecommerce.payment_service.entities.Payment;
import io.github.ecommerce.payment_service.enums.PaymentMethodEnum;
import io.github.ecommerce.payment_service.enums.PaymentStatusEnum;
import io.github.ecommerce.payment_service.exceptions.models.ExternalServiceException;
import io.github.ecommerce.payment_service.exceptions.models.NotFoundException;
import io.github.ecommerce.payment_service.messaging.SagaOutbox;
import io.github.ecommerce.payment_service.messaging.events.SagaMessage;
import io.github.ecommerce.payment_service.repositories.PaymentRepository;
import io.github.ecommerce.payment_service.services.CheckoutService;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.ResultSetExtractor;
import org.springframework.mock.env.MockEnvironment;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationToken;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.SimpleTransactionStatus;
import tools.jackson.databind.json.JsonMapper;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

class CheckoutServiceTests {
    private final PaymentRepository payments = mock(PaymentRepository.class);
    private final MercadoPagoClient provider = mock(MercadoPagoClient.class);
    private final SagaOutbox outbox = mock(SagaOutbox.class);
    private final JdbcTemplate jdbc = mock(JdbcTemplate.class);
    private final PlatformTransactionManager manager = mock(PlatformTransactionManager.class);
    private final MercadoPagoConfig config = new MercadoPagoConfig("test", "fixture-token", "fixture-secret",
        "12345", "", "", "", new MockEnvironment());
    private final Payment payment = new Payment("order", new BigDecimal("50.00"), PaymentMethodEnum.PIX);
    private final String registration = UUID.randomUUID().toString();
    private final StartCheckoutReqDTO request = new StartCheckoutReqDTO("fixture@example.com", null, null, null, null);
    private final CheckoutService service = new CheckoutService(payments, provider, config,
        new WebhookSignature(config), outbox, jdbc, manager, "ecommerce-bff");

    CheckoutServiceTests() {
        when(manager.getTransaction(any())).thenAnswer(invocation -> new SimpleTransactionStatus());
        payment.registerSaga(registration, "buyer");
        when(payments.lockByOrderId("order")).thenReturn(Optional.of(payment));
    }

    @Test
    void approvalPublishesOneCorrelatedEventAndReplayNeverChargesAgain() {
        when(provider.create(payment, request)).thenReturn(approved());
        assertEquals(PaymentStatusEnum.COMPLETED, service.start("order", identity("buyer", "ecommerce-bff"), request).status());
        assertEquals(PaymentStatusEnum.COMPLETED, service.start("order", identity("buyer", "ecommerce-bff"), request).status());
        verify(provider, times(1)).create(payment, request);
        var event = ArgumentCaptor.forClass(SagaMessage.class);
        verify(outbox).enqueue(eq(SagaMessage.ORDER_TOPIC), event.capture());
        assertEquals(SagaMessage.Type.PAYMENT_APPROVED, event.getValue().type());
        assertEquals(registration, event.getValue().causationId());
    }

    @Test
    void unknownProviderOutcomeRemainsPendingWithoutAnotherCreation() {
        when(provider.create(payment, request)).thenThrow(new ExternalServiceException("fixture timeout"));
        var identity = identity("buyer", "ecommerce-bff");
        assertThrows(ExternalServiceException.class, () -> service.start("order", identity, request));
        assertTrue(payment.getCheckoutStartedAt() != null);
        assertEquals(PaymentStatusEnum.PENDING, service.start("order", identity, request).status());
        verify(provider, times(1)).create(payment, request);
        verifyNoInteractions(outbox);
    }

    @Test
    void rejectsDifferentSubjectAndUntrustedClient() {
        assertThrows(NotFoundException.class, () -> service.start("order", identity("other", "ecommerce-bff"), request));
        assertThrows(AccessDeniedException.class, () -> service.start("order", identity("buyer", "unknown-client"), request));
        assertNull(payment.getCheckoutStartedAt());
        verifyNoInteractions(provider, outbox);
    }

    @Test
    @SuppressWarnings("unchecked")
    void repeatedAndOutOfOrderNotificationsReadCurrentProviderStateAndPublishOnce() {
        payment.beginCheckout("test");
        String order = approved().id();
        when(payments.lockById(payment.getId())).thenReturn(Optional.of(payment));
        when(jdbc.query(anyString(), any(ResultSetExtractor.class))).thenReturn(order, null, order, null);
        when(provider.get(order)).thenReturn(approved(), approved(), pending(), pending());
        service.reconcile();
        service.reconcile();
        assertEquals(PaymentStatusEnum.COMPLETED, payment.getStatus());
        var event = ArgumentCaptor.forClass(SagaMessage.class);
        verify(outbox).enqueue(eq(SagaMessage.ORDER_TOPIC), event.capture());
        assertEquals(SagaMessage.Type.PAYMENT_APPROVED, event.getValue().type());
    }

    @Test
    @SuppressWarnings("unchecked")
    void cancellationRacingApprovalWaitsForVerifiedRefundAndAcknowledgesCancellation() {
        payment.beginCheckout("test");
        String cancel = UUID.randomUUID().toString();
        payment.requestProviderCancellation(cancel);
        when(payments.lockById(payment.getId())).thenReturn(Optional.of(payment));
        when(jdbc.query(anyString(), any(ResultSetExtractor.class), eq("test"))).thenReturn(payment.getId(), null);
        when(provider.findByReference(eq(payment.getId()), any(Instant.class))).thenReturn(Optional.of(approved()));
        when(provider.refund(approved().id(), cancel + "-refund")).thenReturn(refunded());
        service.reconcile();
        assertEquals(PaymentStatusEnum.REFUNDED, payment.getStatus());
        assertNull(payment.getCancellationEventId());
        var event = ArgumentCaptor.forClass(SagaMessage.class);
        verify(outbox).enqueue(eq(SagaMessage.ORDER_TOPIC), event.capture());
        assertEquals(SagaMessage.Type.PAYMENT_CANCELLED, event.getValue().type());
        assertEquals(cancel, event.getValue().causationId());
        verify(provider).refund(approved().id(), cancel + "-refund");
    }

    private MercadoPagoOrder approved() {
        return remote("processed", "accredited");
    }

    private MercadoPagoOrder pending() {
        return remote("action_required", "waiting_transfer");
    }

    private MercadoPagoOrder refunded() {
        return remote("refunded", "refunded");
    }

    private MercadoPagoOrder remote(String status, String detail) {
        return MercadoPagoOrder.parse(JsonMapper.builder().build().readTree("""
            {"id":"ORDTSTfixture123","user_id":"12345","country_code":"BRA","type":"online",
             "external_reference":"%s","total_amount":"50.00","total_paid_amount":"50.00",
             "status":"%s","status_detail":"%s",
             "transactions":{"payments":[{"id":"PAYfixture","amount":"50.00","paid_amount":"50.00",
              "status":"%s","status_detail":"%s","payment_method":{"id":"pix","type":"bank_transfer"}}]}}
            """.formatted(payment.getId(), status, detail, status, detail)));
    }

    private JwtAuthenticationToken identity(String subject, String client) {
        Instant now = Instant.now();
        Jwt jwt = Jwt.withTokenValue("fixture").header("alg", "RS256").subject(subject)
            .claim("client_id", client).issuedAt(now).expiresAt(now.plusSeconds(60)).build();
        return new JwtAuthenticationToken(jwt, List.of(new SimpleGrantedAuthority("SCOPE_orders.write"),
            new SimpleGrantedAuthority("SCOPE_orders.read")));
    }
}
