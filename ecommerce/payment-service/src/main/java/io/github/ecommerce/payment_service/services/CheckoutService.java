package io.github.ecommerce.payment_service.services;

import io.github.ecommerce.payment_service.dtos.req.StartCheckoutReqDTO;
import io.github.ecommerce.payment_service.dtos.res.CheckoutResDTO;
import io.github.ecommerce.payment_service.entities.Payment;
import io.github.ecommerce.payment_service.enums.PaymentStatusEnum;
import io.github.ecommerce.payment_service.exceptions.models.NotFoundException;
import io.github.ecommerce.payment_service.integration.mercadopago.MercadoPagoClient;
import io.github.ecommerce.payment_service.integration.mercadopago.MercadoPagoConfig;
import io.github.ecommerce.payment_service.integration.mercadopago.MercadoPagoOrder;
import io.github.ecommerce.payment_service.integration.mercadopago.WebhookSignature;
import io.github.ecommerce.payment_service.messaging.SagaOutbox;
import io.github.ecommerce.payment_service.messaging.events.SagaMessage;
import io.github.ecommerce.payment_service.messaging.events.SagaMessage.Type;
import io.github.ecommerce.payment_service.repositories.PaymentRepository;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationToken;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

import java.time.Instant;
import java.util.Arrays;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Collectors;

@Service
public class CheckoutService {
    private static final Logger log = LoggerFactory.getLogger(CheckoutService.class);
    private final PaymentRepository payments;
    private final MercadoPagoClient provider;
    private final MercadoPagoConfig config;
    private final WebhookSignature signature;
    private final SagaOutbox outbox;
    private final JdbcTemplate jdbc;
    private final TransactionTemplate transaction;
    private final Set<String> buyerClients;

    public CheckoutService(PaymentRepository payments, MercadoPagoClient provider, MercadoPagoConfig config,
                           WebhookSignature signature, SagaOutbox outbox, JdbcTemplate jdbc,
                           PlatformTransactionManager manager,
                           @Value("${PAYMENT_OIDC_CLIENT_ID:${BFF_CLIENT_ID:ecommerce-bff}},${CUSTOMER_OIDC_ADDITIONAL_CLIENT_IDS:}") String clientIds) {
        this.payments = payments;
        this.provider = provider;
        this.config = config;
        this.signature = signature;
        this.outbox = outbox;
        this.jdbc = jdbc;
        this.transaction = new TransactionTemplate(manager);
        this.buyerClients = Arrays.stream(clientIds.split(",")).map(String::strip)
            .filter(id -> !id.isEmpty()).collect(Collectors.toUnmodifiableSet());
    }

    public CheckoutResDTO start(String orderId, JwtAuthenticationToken buyer, StartCheckoutReqDTO request) {
        config.requireEnabled();
        // Commit the intent before sending a charge. Even a lost HTTP response or a
        // process failure cannot cause a second POST on a subsequent checkout.
        boolean create = Boolean.TRUE.equals(transaction.execute(status -> {
            Payment payment = lockBuyerPayment(orderId, buyer, "orders.write");
            MercadoPagoClient.validateCheckout(payment, request);
            if (payment.getCheckoutStartedAt() != null) config.requireEnvironment(payment.getProviderEnvironment());
            return payment.beginCheckout(config.mode());
        }));
        if (create) {
            transaction.executeWithoutResult(status -> {
                Payment payment = lockBuyerPayment(orderId, buyer, "orders.write");
                if (payment.getProviderOrderId() == null && payment.getStatus() == PaymentStatusEnum.PENDING) {
                    if (payment.getCancellationEventId() != null) {
                        payment.cancelBeforeSubmission();
                        acknowledgeCancellation(payment);
                    } else {
                        apply(payment, provider.create(payment, request));
                    }
                }
            });
        }
        return find(orderId, buyer, "orders.write");
    }

    public CheckoutResDTO find(String orderId, JwtAuthenticationToken buyer, String scope) {
        return transaction.execute(status -> response(lockBuyerPayment(orderId, buyer, scope)));
    }

    private Payment lockBuyerPayment(String orderId, JwtAuthenticationToken buyer, String scope) {
        if (buyer == null || !buyer.getAuthorities().stream().anyMatch(a -> a.getAuthority().equals("SCOPE_" + scope)))
            throw new AccessDeniedException("Identidade de comprador obrigatória.");
        String subject = buyer.getToken().getSubject();
        String client = buyer.getToken().getClaimAsString("client_id");
        if (client == null || !buyerClients.contains(client) || subject == null || subject.equals(client))
            throw new AccessDeniedException("Identidade de comprador obrigatória.");
        Payment payment = payments.lockByOrderId(orderId).orElseThrow(() -> new NotFoundException("Pagamento não encontrado."));
        if (!subject.equals(payment.getBuyerSubject())) throw new NotFoundException("Pagamento não encontrado.");
        return payment;
    }

    private CheckoutResDTO response(Payment payment) {
        return new CheckoutResDTO(payment.getId(), payment.getOrderId(), payment.getAmount(), "BRL",
            payment.getMethod(), payment.getStatus(), payment.getCheckoutStartedAt() != null,
            payment.getCancellationEventId() != null, payment.getProviderOrderId(), payment.getProviderPaymentId(),
            payment.getProviderStatus(), payment.getProviderStatusDetail(), payment.getPixCode(), payment.getPixQrCodeBase64());
    }

    public void receive(String id, String requestId, String signed, String type) {
        signature.verify(id, requestId, signed);
        if (!"order".equals(type)) throw new IllegalArgumentException("Notificação não suportada.");
        // The signed resource identifier is the only input retained; the body
        // may contain financial or personal data and is not authoritative.
        jdbc.update("""
            insert into mercado_pago_notifications(provider_order_id) values (?)
            on conflict (provider_order_id) do update set
                received_at = now(), attempts = 0, next_attempt_at = now()
            """, id);
    }

    @Scheduled(fixedDelayString = "${ecommerce.mercado-pago.poll-ms:5000}")
    public void reconcile() {
        if (!config.enabled()) return;
        for (int i = 0; i < 10; i++) {
            if (!Boolean.TRUE.equals(transaction.execute(status -> processNotification()))) break;
        }
        for (int i = 0; i < 10; i++) {
            if (!Boolean.TRUE.equals(transaction.execute(status -> reconcileNext()))) break;
        }
    }

    private boolean processNotification() {
        String id = jdbc.query("""
            select provider_order_id from mercado_pago_notifications
            where next_attempt_at <= now() order by next_attempt_at
            limit 1 for update skip locked
            """, rs -> rs.next() ? rs.getString(1) : null);
        if (id == null) return false;
        try {
            MercadoPagoOrder remote = provider.get(id);
            var payment = payments.lockById(remote.reference());
            if (payment.isPresent() && payment.get().getCheckoutStartedAt() != null) {
                Payment local = payment.get();
                config.requireEnvironment(local.getProviderEnvironment());
                // Fetch again after acquiring the lock so concurrent workers cannot
                // apply an older notification ahead of a more recent snapshot.
                apply(local, provider.get(id));
            }
            jdbc.update("delete from mercado_pago_notifications where provider_order_id = ?", id);
        } catch (io.github.ecommerce.payment_service.exceptions.models.ExternalServiceException |
                 io.github.ecommerce.payment_service.exceptions.models.BusinessException e) {
            jdbc.update("""
                update mercado_pago_notifications set attempts = attempts + 1,
                    next_attempt_at = case when attempts >= 11 then null else now() + interval '1 minute' end
                where provider_order_id = ?
                """, id);
            log.warn("Notificação Mercado Pago aguarda reconciliação.");
        }
        return true;
    }

    private boolean reconcileNext() {
        String id = jdbc.query("""
            select id from payments where checkout_started_at is not null
                and provider_environment = ? and reconcile_after <= now()
                and (status = 'PENDING' or cancellation_event_id is not null)
            order by reconcile_after, id limit 1 for update skip locked
            """, rs -> rs.next() ? rs.getString(1) : null, config.mode());
        if (id == null) return false;
        Payment payment = payments.lockById(id).orElseThrow();
        payment.scheduleReconciliation(Instant.now().plusSeconds(60));
        try {
            var remote = payment.getProviderOrderId() == null
                ? provider.findByReference(payment.getId(), payment.getCheckoutStartedAt())
                : java.util.Optional.of(provider.get(payment.getProviderOrderId()));
            if (remote.isPresent()) {
                apply(payment, remote.get());
                reverseIfRequested(payment, remote.get());
            }
        } catch (io.github.ecommerce.payment_service.exceptions.models.ExternalServiceException |
                 io.github.ecommerce.payment_service.exceptions.models.BusinessException e) {
            log.warn("Pagamento {} aguarda reconciliação Mercado Pago.", id);
        }
        return true;
    }

    private void reverseIfRequested(Payment payment, MercadoPagoOrder remote) {
        String cancellation = payment.getCancellationEventId();
        if (cancellation == null) return;
        if ("processed".equals(remote.status()) && "accredited".equals(remote.detail()) &&
            payment.getStatus() == PaymentStatusEnum.COMPLETED && payment.reserveReversalAttempt("refund")) {
            apply(payment, provider.refund(remote.id(), cancellation + "-refund"));
        } else if (payment.getStatus() == PaymentStatusEnum.PENDING &&
            ("created".equals(remote.status()) || "action_required".equals(remote.status())) &&
            payment.reserveReversalAttempt("cancel")) {
            apply(payment, provider.cancel(remote.id(), cancellation + "-cancel"));
        }
    }

    private void apply(Payment payment, MercadoPagoOrder remote) {
        config.requireEnvironment(payment.getProviderEnvironment());
        PaymentStatusEnum next = remote.verify(payment, config);
        boolean changed = payment.applyProviderState(remote.id(), remote.transactionId(), remote.status(), remote.detail(),
            remote.updatedAt(), next, remote.pixCode(), remote.pixQrCodeBase64());
        String cancellation = payment.getCancellationEventId();
        if (cancellation != null && (payment.getStatus() == PaymentStatusEnum.CANCELLED ||
            payment.getStatus() == PaymentStatusEnum.FAILED || payment.getStatus() == PaymentStatusEnum.REFUNDED)) {
            acknowledgeCancellation(payment);
        } else if (changed && cancellation == null) {
            Type event = switch (payment.getStatus()) {
                case COMPLETED -> Type.PAYMENT_APPROVED;
                case FAILED, CANCELLED -> Type.PAYMENT_REJECTED;
                case REFUNDED -> Type.PAYMENT_REFUNDED;
                case PENDING -> null;
            };
            if (event != null) emit(payment, payment.getRegistrationEventId(), event);
        }
    }

    private void acknowledgeCancellation(Payment payment) {
        jdbc.update("insert into saga_closed_orders(order_id) values (?) on conflict do nothing", payment.getOrderId());
        emit(payment, payment.getCancellationEventId(), Type.PAYMENT_CANCELLED);
        payment.cancellationAcknowledged();
    }

    private void emit(Payment payment, String cause, Type result) {
        outbox.enqueue(SagaMessage.ORDER_TOPIC, new SagaMessage(UUID.randomUUID().toString(),
            payment.getOrderId(), cause, result, java.util.List.of(), null, null));
    }
}
