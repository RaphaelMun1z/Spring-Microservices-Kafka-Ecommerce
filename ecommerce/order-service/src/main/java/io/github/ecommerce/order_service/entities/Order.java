package io.github.ecommerce.order_service.entities;

import io.github.ecommerce.order_service.enums.OrderStatusEnum;
import io.github.ecommerce.order_service.enums.PaymentMethodEnum;

import jakarta.persistence.*;
import io.github.ecommerce.order_service.exceptions.models.BusinessException;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.time.Instant;
import java.util.List;
import java.util.HashMap;
import java.util.Map;
import java.util.UUID;

@Entity(name = "PurchaseOrder")
@Table(name = "orders")
public class Order {
    @Id
    @Column(length = 36)
    private String id;

    @Column(length = 100)
    private String customerId;

    @Column(length = 100)
    private String idempotencyKey;

    @Column(nullable = false)
    private boolean identityBound;
    @OneToMany(cascade = CascadeType.ALL, orphanRemoval = true)
    @JoinColumn(name = "order_id", nullable = false)
    @OrderColumn(name = "item_position")
    private List<OrderItem> items = new ArrayList<>();

    @ElementCollection
    @CollectionTable(name = "order_addresses", joinColumns = @JoinColumn(name = "order_id"))
    @MapKeyColumn(name = "address_kind", length = 10)
    private Map<String, AddressSnapshot> addresses = new HashMap<>();

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 30)
    private PaymentMethodEnum paymentMethod;
    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 30)
    private OrderStatusEnum status;
    @Column(nullable = false)
    private Instant createdAt;
    @Column(nullable = false)
    private Instant updatedAt;

    private Instant creationPublishedAt;

    @Column(nullable = false)
    private boolean sagaManaged;

    @Column(length = 40)
    private String failureReason;

    @org.hibernate.annotations.JdbcTypeCode(org.hibernate.type.SqlTypes.JSON)
    @Column(name = "pricing_snapshot", columnDefinition = "jsonb")
    private PricingSnapshot pricing;

    protected Order() {}

    public Order(List<OrderItem> items, PaymentMethodEnum paymentMethod, String customerId, String idempotencyKey) {
        this(items, paymentMethod, customerId, idempotencyKey, null, null);
    }

    public Order(List<OrderItem> items, PaymentMethodEnum paymentMethod, String customerId, String idempotencyKey,
                 AddressSnapshot shipping, AddressSnapshot billing) {
        if (items == null || items.isEmpty() || items.size() > 100 || items.stream().anyMatch(java.util.Objects::isNull) || paymentMethod == null) {
            throw new BusinessException("Pedido deve possuir itens e método de pagamento válidos.");
        }
        if (customerId != null && (customerId.isBlank() || customerId.length() > 100)) {
            throw new BusinessException("Identificador do cliente inválido.");
        }
        this.id = UUID.randomUUID().toString();
        this.items.addAll(List.copyOf(items));
        var quantities = new HashMap<String, Integer>();
        try {
            items.forEach(item -> quantities.merge(item.getProductId(), item.getQuantity(), Math::addExact));
        } catch (ArithmeticException e) {
            throw new BusinessException("Quantidade total do produto excede o limite de estoque.");
        }
        if (getTotalAmount().compareTo(new BigDecimal("999999999999.99")) > 0) {
            throw new BusinessException("Valor total excede o limite de pagamento.");
        }
        if (shipping != null) addresses.put("SHIPPING", shipping);
        if (billing != null) addresses.put("BILLING", billing);
        this.customerId = customerId;
        this.idempotencyKey = idempotencyKey;
        this.paymentMethod = paymentMethod;
        this.status = OrderStatusEnum.CREATED;
        this.createdAt = Instant.now();
        this.updatedAt = this.createdAt;
    }

    public String getId() {
        return id;
    }

    public List<OrderItem> getItems() {
        return List.copyOf(items);
    }

    public AddressSnapshot getShippingAddress() { return addresses.get("SHIPPING"); }

    public AddressSnapshot getBillingAddress() { return addresses.get("BILLING"); }

    public PaymentMethodEnum getPaymentMethod() {
        return paymentMethod;
    }

    public PricingSnapshot getPricing() {
        return pricing == null ? PricingSnapshot.regular(items) : pricing;
    }

    public void setPricing(PricingSnapshot pricing) {
        if (this.pricing != null || sagaManaged || status != OrderStatusEnum.CREATED ||
            pricing.subtotal().compareTo(PricingSnapshot.regular(items).subtotal()) != 0 ||
            pricing.totalAmount().signum() <= 0) {
            throw new BusinessException("Valor do checkout invalido. Pedidos gratuitos exigem fluxo proprio.");
        }
        this.pricing = pricing;
    }

    public BigDecimal getTotalAmount() {
        return getPricing().totalAmount();
    }

    public OrderStatusEnum getStatus() {
        return status;
    }

    public Instant getCreatedAt() {
        return createdAt;
    }

    public Instant getUpdatedAt() {
        return updatedAt;
    }

    public String getCustomerId() {
        return customerId;
    }

    public boolean isIdentityBound() { return identityBound; }

    public void bindIdentity() {
        if (customerId == null) {
            throw new BusinessException("Identidade do cliente obrigatória.");
        }
        identityBound = true;
    }

    public Instant getCreationPublishedAt() {
        return creationPublishedAt;
    }

    public void markCreationPublished() {
        if (creationPublishedAt == null) {
            creationPublishedAt = Instant.now();
            updatedAt = creationPublishedAt;
        }
    }

    public void requestCancellation() {
        if (status == OrderStatusEnum.CANCELLATION_REQUESTED || status == OrderStatusEnum.CANCELLED ||
            status == OrderStatusEnum.FAILED) {
            return;
        }
        if (status == OrderStatusEnum.COMPLETED || status == OrderStatusEnum.PAYMENT_APPROVED ||
            status == OrderStatusEnum.REFUND_REQUESTED || status == OrderStatusEnum.REFUND_PENDING_INVENTORY ||
            status == OrderStatusEnum.REFUNDED) {
            throw new BusinessException("Pedido concluído exige tratamento de estorno.");
        }
        this.status = OrderStatusEnum.CANCELLATION_REQUESTED;
        this.updatedAt = Instant.now();
    }

    public boolean isSagaManaged() { return sagaManaged; }

    public String getFailureReason() { return failureReason; }

    public void startSaga() {
        sagaManaged = true;
    }

    public boolean inventoryReserved() {
        if (status != OrderStatusEnum.CREATED) {
            return false;
        }
        changeStatus(OrderStatusEnum.INVENTORY_RESERVED);
        return true;
    }

    public void paymentPending() {
        if (status == OrderStatusEnum.INVENTORY_RESERVED) {
            changeStatus(OrderStatusEnum.AWAITING_PAYMENT);
        }
    }

    public boolean paymentApproved() {
        if (status != OrderStatusEnum.AWAITING_PAYMENT && status != OrderStatusEnum.INVENTORY_RESERVED) return false;
        changeStatus(OrderStatusEnum.PAYMENT_APPROVED);
        return true;
    }

    public void inventoryConfirmed() {
        if (status == OrderStatusEnum.PAYMENT_APPROVED) changeStatus(OrderStatusEnum.COMPLETED);
        else if (status == OrderStatusEnum.REFUND_PENDING_INVENTORY) changeStatus(OrderStatusEnum.REFUNDED);
    }

    public boolean inventoryConfirmationFailed() {
        if (status != OrderStatusEnum.PAYMENT_APPROVED && status != OrderStatusEnum.REFUND_PENDING_INVENTORY) return false;
        failureReason = status == OrderStatusEnum.REFUND_PENDING_INVENTORY ? "PAYMENT_REFUNDED" : "INVENTORY_CONFIRMATION_FAILED";
        changeStatus(OrderStatusEnum.CANCELLATION_REQUESTED);
        return true;
    }

    public boolean requestRefund() {
        if (status == OrderStatusEnum.REFUND_REQUESTED || status == OrderStatusEnum.REFUNDED) return false;
        if (status != OrderStatusEnum.COMPLETED || !sagaManaged)
            throw new BusinessException("Estorno exige pedido concluído gerenciado pela Saga.");
        changeStatus(OrderStatusEnum.REFUND_REQUESTED);
        return true;
    }

    public void paymentRefunded() {
        if (status == OrderStatusEnum.PAYMENT_APPROVED) changeStatus(OrderStatusEnum.REFUND_PENDING_INVENTORY);
        else if (status == OrderStatusEnum.COMPLETED ||
            status == OrderStatusEnum.REFUND_REQUESTED) changeStatus(OrderStatusEnum.REFUNDED);
    }

    public boolean reject(String reason) {
        if (status != OrderStatusEnum.CREATED && status != OrderStatusEnum.INVENTORY_RESERVED &&
            status != OrderStatusEnum.AWAITING_PAYMENT) {
            return false;
        }
        failureReason = reason;
        requestCancellation();
        return true;
    }

    public void compensationBlocked() {
        if (status == OrderStatusEnum.CANCELLATION_REQUESTED || status == OrderStatusEnum.REFUND_REQUESTED) {
            changeStatus(OrderStatusEnum.CANCELLATION_BLOCKED);
        }
    }

    public void compensationCompleted() {
        if (status == OrderStatusEnum.CANCELLATION_REQUESTED) {
            if ("PAYMENT_REFUNDED".equals(failureReason)) changeStatus(OrderStatusEnum.REFUNDED);
            else changeStatus(failureReason == null ? OrderStatusEnum.CANCELLED : OrderStatusEnum.FAILED);
        }
    }

    private void changeStatus(OrderStatusEnum newStatus) {
        status = newStatus;
        updatedAt = Instant.now();
    }
}
