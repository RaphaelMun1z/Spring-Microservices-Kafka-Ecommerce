package io.github.ecommerce.payment_service.entities;

import io.github.ecommerce.payment_service.enums.PaymentMethodEnum;
import io.github.ecommerce.payment_service.enums.PaymentStatusEnum;

import jakarta.persistence.*;
import io.github.ecommerce.payment_service.exceptions.models.BusinessException;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.Instant;
import java.util.UUID;

@Entity
@Table(name = "payments")
public class Payment {
    @Id
    @Column(length = 36)
    private String id;
    @Column(nullable = false, unique = true, length = 100)
    private String orderId;
    @Column(nullable = false, precision = 14, scale = 2)
    private BigDecimal amount;
    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 30)
    private PaymentMethodEnum method;
    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 30)
    private PaymentStatusEnum status;
    @Column(nullable = false)
    private Instant createdAt;
    @Column(nullable = false)
    private Instant updatedAt;

    @Column(nullable = false)
    private boolean sagaManaged;

    @Column(length = 100)
    private String buyerSubject;
    @Column(length = 36)
    private String registrationEventId;
    @Column(length = 36)
    private String cancellationEventId;
    @Column(length = 20)
    private String providerEnvironment;
    private Instant checkoutStartedAt;
    @Column(length = 64, unique = true)
    private String providerOrderId;
    @Column(length = 64, unique = true)
    private String providerPaymentId;
    @Column(length = 40)
    private String providerStatus;
    @Column(length = 100)
    private String providerStatusDetail;
    private Instant providerUpdatedAt;
    private Instant reconcileAfter;
    @Column(nullable = false)
    private int reversalAttempts;
    @Column(length = 10)
    private String reversalOperation;
    @Column(columnDefinition = "text")
    private String pixCode;
    @Column(columnDefinition = "text")
    private String pixQrCodeBase64;

    protected Payment() {}

    public Payment(
        String orderId,
        BigDecimal amount,
        PaymentMethodEnum method
    ) {
        if (orderId == null || orderId.isBlank() || orderId.length() > 100 ||
            amount == null || amount.signum() <= 0 ||
            amount.compareTo(new BigDecimal("999999999999.99")) > 0 || method == null) {
            throw new BusinessException("Dados de pagamento inválidos.");
        }
        try {
            this.amount = amount.setScale(2, RoundingMode.UNNECESSARY);
        } catch (ArithmeticException e) {
            throw new BusinessException("Valor do pagamento deve ter até duas casas decimais.");
        }
        this.id = UUID.randomUUID().toString();
        this.orderId = orderId;
        this.method = method;
        this.status = PaymentStatusEnum.PENDING;
        this.createdAt = Instant.now();
        this.updatedAt = this.createdAt;
    }

    public String getId() {
        return id;
    }

    public String getOrderId() {
        return orderId;
    }

    public BigDecimal getAmount() {
        return amount;
    }

    public PaymentMethodEnum getMethod() {
        return method;
    }

    public PaymentStatusEnum getStatus() {
        return status;
    }

    public Instant getCreatedAt() {
        return createdAt;
    }

    public Instant getUpdatedAt() {
        return updatedAt;
    }

    public boolean isSagaManaged() { return sagaManaged; }
    public void startSaga() { sagaManaged = true; }

    public void registerSaga(String eventId, String subject) {
        if (buyerSubject != null && !buyerSubject.equals(subject)) {
            throw new BusinessException("Identidade do pagamento divergente.");
        }
        if (subject != null && (subject.isBlank() || subject.length() > 100)) {
            throw new BusinessException("Identidade do pagamento inválida.");
        }
        sagaManaged = true;
        buyerSubject = subject;
        registrationEventId = eventId;
    }

    public String getBuyerSubject() { return buyerSubject; }
    public String getRegistrationEventId() { return registrationEventId; }
    public String getCancellationEventId() { return cancellationEventId; }
    public String getProviderEnvironment() { return providerEnvironment; }
    public Instant getCheckoutStartedAt() { return checkoutStartedAt; }
    public String getProviderOrderId() { return providerOrderId; }
    public String getProviderPaymentId() { return providerPaymentId; }
    public String getProviderStatus() { return providerStatus; }
    public String getProviderStatusDetail() { return providerStatusDetail; }
    public Instant getProviderUpdatedAt() { return providerUpdatedAt; }
    public String getPixCode() { return pixCode; }
    public String getPixQrCodeBase64() { return pixQrCodeBase64; }

    public boolean beginCheckout(String environment) {
        if (checkoutStartedAt != null) return false;
        if (status != PaymentStatusEnum.PENDING || !sagaManaged || registrationEventId == null ||
            cancellationEventId != null) {
            throw new BusinessException("Pagamento indisponível para checkout.");
        }
        providerEnvironment = environment;
        checkoutStartedAt = Instant.now();
        reconcileAfter = checkoutStartedAt;
        return true;
    }

    public void requestProviderCancellation(String eventId) {
        if (!eventId.equals(cancellationEventId)) {
            reversalAttempts = 0;
            reversalOperation = null;
        }
        cancellationEventId = eventId;
        reconcileAfter = Instant.now();
    }

    public void cancellationAcknowledged() {
        cancellationEventId = null;
    }

    /** The caller that committed a new intent can cancel before sending its only POST. */
    public void cancelBeforeSubmission() {
        if (checkoutStartedAt == null || providerOrderId != null || status != PaymentStatusEnum.PENDING ||
            cancellationEventId == null) throw new BusinessException("Cancelamento anterior ao envio inválido.");
        status = PaymentStatusEnum.CANCELLED;
        updatedAt = Instant.now();
    }

    public boolean reserveReversalAttempt(String operation) {
        if (!operation.equals(reversalOperation)) {
            reversalOperation = operation;
            reversalAttempts = 0;
        }
        if (reversalAttempts >= 5) return false;
        reversalAttempts++;
        return true;
    }

    public void scheduleReconciliation(Instant next) {
        reconcileAfter = next;
    }

    /** Only verified provider snapshots can change a provider-backed payment. */
    public boolean applyProviderState(String order, String transaction, String remoteStatus, String detail,
                                      Instant remoteUpdatedAt, PaymentStatusEnum next, String code, String qr) {
        if (checkoutStartedAt == null ||
            (providerOrderId != null && !providerOrderId.equals(order)) ||
            (providerPaymentId != null && transaction != null && !providerPaymentId.equals(transaction))) {
            throw new BusinessException("Identificadores do provedor divergentes.");
        }
        if (providerUpdatedAt != null && remoteUpdatedAt != null && remoteUpdatedAt.isBefore(providerUpdatedAt)) {
            return false;
        }
        if (status != next && status != PaymentStatusEnum.PENDING &&
            !(status == PaymentStatusEnum.COMPLETED && next == PaymentStatusEnum.REFUNDED)) {
            return false;
        }
        providerOrderId = order;
        if (transaction != null) providerPaymentId = transaction;
        providerStatus = remoteStatus;
        providerStatusDetail = detail;
        if (remoteUpdatedAt != null) providerUpdatedAt = remoteUpdatedAt;
        if (next == PaymentStatusEnum.PENDING && method == PaymentMethodEnum.PIX) {
            if (code != null) pixCode = code;
            if (qr != null) pixQrCodeBase64 = qr;
        } else {
            pixCode = null;
            pixQrCodeBase64 = null;
        }
        boolean changed = status != next;
        status = next;
        updatedAt = Instant.now();
        return changed;
    }

    public void cancelPending() {
        if (status == PaymentStatusEnum.CANCELLED) {
            return;
        }
        if (status != PaymentStatusEnum.PENDING || checkoutStartedAt != null) {
            throw new BusinessException("Somente pagamentos pendentes podem ser cancelados.");
        }
        status = PaymentStatusEnum.CANCELLED;
        updatedAt = Instant.now();
    }
}
