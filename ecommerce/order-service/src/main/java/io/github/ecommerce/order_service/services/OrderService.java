package io.github.ecommerce.order_service.services;

import io.github.ecommerce.order_service.dtos.req.CreateOrderReqDTO;
import io.github.ecommerce.order_service.dtos.req.OrderItemReqDTO;
import io.github.ecommerce.order_service.dtos.res.OrderItemResDTO;
import io.github.ecommerce.order_service.dtos.res.OrderResDTO;
import io.github.ecommerce.order_service.entities.Order;
import io.github.ecommerce.order_service.entities.OrderItem;
import io.github.ecommerce.order_service.entities.AddressSnapshot;
import io.github.ecommerce.order_service.entities.DiscountRule;
import io.github.ecommerce.order_service.dtos.res.CheckoutQuoteResDTO;
import java.util.UUID;
import io.github.ecommerce.order_service.enums.OrderStatusEnum;
import io.github.ecommerce.order_service.exceptions.models.NotFoundException;
import io.github.ecommerce.order_service.messaging.SagaOutbox;
import io.github.ecommerce.order_service.messaging.events.SagaMessage;
import io.github.ecommerce.order_service.messaging.events.SagaMessage.Type;
import java.time.Instant;
import org.springframework.stereotype.Service;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.jdbc.core.JdbcTemplate;

import java.util.List;
import java.util.Objects;
import java.util.Arrays;
import java.util.Set;
import java.util.stream.Collectors;
import io.github.ecommerce.order_service.repositories.OrderRepository;
import io.github.ecommerce.order_service.exceptions.models.BusinessException;
import io.github.ecommerce.order_service.exceptions.models.DuplicatedResourceException;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.validation.annotation.Validated;
import jakarta.validation.Valid;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationToken;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Sort;


@Service
@Validated
public class OrderService {
    private final SagaOutbox outbox;
    private final OrderRepository orders;
    private final ProductClient products;
    private final CustomerClient customers;
    private final JdbcTemplate jdbc;
    private final PricingService pricing;
    private final Set<String> customerClients;

    public OrderService(SagaOutbox outbox, OrderRepository orders, ProductClient products, CustomerClient customers, JdbcTemplate jdbc, PricingService pricing,
                        @Value("${ORDER_OIDC_CLIENT_ID:${BFF_CLIENT_ID:ecommerce-bff}},${CUSTOMER_OIDC_ADDITIONAL_CLIENT_IDS:}") String customerClientIds) {
        this.outbox = outbox;
        this.orders = orders;
        this.products = products;
        this.customers = customers;
        this.jdbc = jdbc;
        this.pricing = pricing;
        this.customerClients = Arrays.stream(customerClientIds.split(","))
            .map(String::strip).filter(id -> !id.isEmpty()).collect(Collectors.toUnmodifiableSet());
        if (customerClients.isEmpty()) {
            throw new IllegalArgumentException("Ao menos um cliente OAuth de comprador deve ser configurado.");
        }
    }

    @Transactional
    public OrderResDTO createOrder(@Valid CreateOrderReqDTO request, String idempotencyKey) {
        return toResponse(requireOrder(persistOrder(request, idempotencyKey)));
    }

    private String persistOrder(CreateOrderReqDTO request, String idempotencyKey) {
        JwtAuthenticationToken identity = authenticatedIdentity();
        String owner = checkoutOwner(request, identity);
        String coupon = DiscountRule.normalizeCode(request.couponCode());
        if (idempotencyKey != null) {
            if (idempotencyKey.isBlank() || idempotencyKey.length() > 100) {
                throw new BusinessException("Idempotency-Key inválida.");
            }
            // Serialize requests for the same key, including the first insertion.
            jdbc.query("select pg_advisory_xact_lock(hashtextextended(?, 0))",
                rs -> null, (identity != null) + ":" + Objects.toString(owner, "") + ":" + idempotencyKey);
            var previous = orders.findByIdentityBoundAndCustomerIdAndIdempotencyKey(
                identity != null, owner, idempotencyKey);
            if (previous.isPresent()) {
                Order order = previous.get();
                var requestedItems = request.items().stream()
                    .map(item -> new SagaMessage.Item(item.productId(), item.quantity())).toList();
                var storedItems = order.getItems().stream()
                    .map(item -> new SagaMessage.Item(item.getProductId(), item.getQuantity())).toList();
                if (!requestedItems.equals(storedItems) || order.getPaymentMethod() != request.paymentMethod()
                    || !Objects.equals(order.getCustomerId(), owner)
                    || !Objects.equals(addressId(order.getShippingAddress()), request.shippingAddressId())
                    || !Objects.equals(addressId(order.getBillingAddress()), request.billingAddressId())
                    || !Objects.equals(order.getPricing().couponCode(), coupon)
                    || request.expectedTotal() != null && order.getTotalAmount().compareTo(request.expectedTotal()) != 0) {
                    throw new DuplicatedResourceException("Chave de idempotência já usada com dados diferentes.");
                }
                return order.getId();
            }
        }
        Order order = checkout(request, identity, owner, idempotencyKey);
        String customerKey = customerKey(owner, identity != null);
        order.setPricing(pricing.calculate(order.getItems(), coupon, customerKey));
        if (request.expectedTotal() != null && order.getTotalAmount().compareTo(request.expectedTotal()) != 0) {
            throw new DuplicatedResourceException("Cotação alterada. Consulte o total atual antes de confirmar.");
        }
        order.startSaga();
        orders.saveAndFlush(order);
        pricing.reserve(order.getId(), customerKey, order.getPricing());
        enqueue(order, Type.RESERVE);
        return order.getId();
    }

    @Transactional
    public CheckoutQuoteResDTO quote(@Valid CreateOrderReqDTO request) {
        JwtAuthenticationToken identity = authenticatedIdentity();
        String owner = checkoutOwner(request, identity);
        Order order = checkout(request, identity, owner, null);
        var calculation = pricing.calculate(order.getItems(), DiscountRule.normalizeCode(request.couponCode()),
            customerKey(owner, identity != null));
        return new CheckoutQuoteResDTO(order.getItems().stream().map(item -> new CheckoutQuoteResDTO.Line(
            item.getProductId(), item.getProductName(), item.getQuantity(), item.getUnitPrice(), item.getSubtotal(),
            item.getSku())).toList(), calculation, "BRL");
    }

    private String checkoutOwner(CreateOrderReqDTO request, JwtAuthenticationToken identity) {
        if (identity != null && !isCustomer(identity)) {
            throw new org.springframework.security.access.AccessDeniedException("Identidade de cliente obrigatória.");
        }
        String owner = identity == null ? request.customerId() : identity.getToken().getSubject();
        if (identity != null && request.customerId() != null && !owner.equals(request.customerId())) {
            throw new BusinessException("Identificador do cliente deve coincidir com a identidade autenticada.");
        }
        return owner;
    }

    private String customerKey(String owner, boolean identityBound) {
        return owner == null ? null : (identityBound ? "oidc:" : "local:") + owner;
    }

    private Order checkout(CreateOrderReqDTO request, JwtAuthenticationToken identity, String owner, String idempotencyKey) {
        if (identity != null && request.shippingAddressId() == null) {
            throw new BusinessException("Endereço de entrega obrigatório.");
        }
        if (identity == null && (request.shippingAddressId() != null || request.billingAddressId() != null)) {
            throw new BusinessException("Autenticação obrigatória para selecionar endereços.");
        }
        boolean sameAddress = request.shippingAddressId() != null &&
            request.shippingAddressId().equals(request.billingAddressId());
        AddressSnapshot shipping = request.shippingAddressId() == null ? null
            : customers.address(request.shippingAddressId(), sameAddress ? "BOTH" : "SHIPPING",
                identity.getToken().getTokenValue());
        AddressSnapshot billing = sameAddress ? shipping : request.billingAddressId() == null ? null
            : customers.address(request.billingAddressId(), "BILLING", identity.getToken().getTokenValue());
        var quotes = products.quote(request.items().stream().map(OrderItemReqDTO::productId).distinct().toList());
        List<OrderItem> items = request.items().stream().map(item -> {
            var product = quotes.get(item.productId());
            return new OrderItem(product.id(), product.name(), item.quantity(), product.unitPrice(), product.sku());
        }).toList();
        Order order = new Order(items, request.paymentMethod(), owner, idempotencyKey, shipping, billing);
        if (identity != null) {
            order.bindIdentity();
        }
        return order;
    }

    @Transactional
    public OrderResDTO publishCreation(String id) {
        Order order = lockOrder(id);
        if (!order.isSagaManaged() && order.getStatus() == OrderStatusEnum.CREATED) {
            order.startSaga();
            enqueue(order, Type.RESERVE);
        }
        return toResponse(order);
    }

    @Transactional(readOnly = true)
    public OrderResDTO findOrder(String id) {
        Order order = requireOrder(id);
        requireOwner(order);
        return toResponse(order);
    }

    @Transactional(readOnly = true)
    public Page<OrderResDTO> listOrders(int page, int size) {
        if (page < 0 || size < 1 || size > 100) {
            throw new BusinessException("Parâmetros de paginação inválidos.");
        }
        var pageable = PageRequest.of(page, size, Sort.by(Sort.Direction.DESC, "createdAt", "id"));
        var identity = authenticatedIdentity();
        if (identity != null && !isAdmin(identity) && !isCustomer(identity)) {
            throw new org.springframework.security.access.AccessDeniedException("Identidade de cliente obrigatória.");
        }
        var result = identity == null || isAdmin(identity) ? orders.findAll(pageable)
            : orders.findByIdentityBoundTrueAndCustomerId(identity.getToken().getSubject(), pageable);
        return result.map(this::toResponse);
    }

    @Transactional
    public OrderResDTO requestCancellation(String id) {
        Order order = lockOrder(id);
        requireOwner(order);
        var before = order.getStatus();
        order.requestCancellation();
        if (order.getStatus() == OrderStatusEnum.CANCELLATION_REQUESTED &&
            (before != order.getStatus() || !order.isSagaManaged())) {
            order.startSaga();
            enqueue(order, Type.CANCEL_PAYMENT);
        }
        return toResponse(order);
    }

    @Transactional
    public OrderResDTO requestRefund(String id) {
        var identity = authenticatedIdentity();
        if (identity == null || !isAdmin(identity))
            throw new org.springframework.security.access.AccessDeniedException("Permissão administrativa obrigatória.");
        Order order = lockOrder(id);
        if (order.requestRefund()) enqueue(order, Type.CANCEL_PAYMENT);
        return toResponse(order);
    }

    @Transactional
    public void consume(SagaMessage message) {
        Order order = lockOrder(message.orderId());
        if (!order.isSagaManaged()) {
            throw new IllegalArgumentException("Pedido fora da Saga v1.");
        }
        if (!outbox.accept(message)) {
            return;
        }
        if (!isCurrentReply(message)) {
            return;
        }
        switch (message.type()) {
            case INVENTORY_RESERVED -> {
                if (order.inventoryReserved()) {
                    enqueue(order, Type.REGISTER_PAYMENT);
                }
            }
            case PAYMENT_PENDING -> order.paymentPending();
            case PAYMENT_APPROVED -> {
                if (order.paymentApproved()) enqueue(order, Type.CONFIRM);
            }
            case INVENTORY_CONFIRMED -> order.inventoryConfirmed();
            case INVENTORY_CONFIRMATION_FAILED -> {
                if (order.inventoryConfirmationFailed()) enqueue(order, Type.CANCEL_PAYMENT);
            }
            case INVENTORY_REJECTED, PAYMENT_REJECTED -> {
                if (order.reject(message.type().name())) {
                    enqueue(order, Type.CANCEL_PAYMENT);
                }
            }
            case PAYMENT_CANCELLED -> {
                if (order.getStatus() == OrderStatusEnum.CANCELLATION_REQUESTED) {
                    enqueue(order, Type.RELEASE);
                } else if (order.getStatus() == OrderStatusEnum.REFUND_REQUESTED) {
                    order.paymentRefunded();
                }
            }
            case PAYMENT_REFUNDED -> {
                order.paymentRefunded();
                if (order.reject(Type.PAYMENT_REFUNDED.name())) enqueue(order, Type.CANCEL_PAYMENT);
            }
            case INVENTORY_RELEASED -> order.compensationCompleted();
            case COMPENSATION_BLOCKED -> order.compensationBlocked();
            default -> throw new IllegalArgumentException("Evento não reconhecido pelo Order.");
        }
        if (order.getStatus() == OrderStatusEnum.CANCELLED || order.getStatus() == OrderStatusEnum.FAILED ||
            order.getStatus() == OrderStatusEnum.REFUNDED) {
            pricing.release(order.getId());
        }
    }

    private Order lockOrder(String id) {
        return orders.lockById(id)
            .orElseThrow(() -> new NotFoundException("Pedido não encontrado."));
    }

    private boolean isCurrentReply(SagaMessage message) {
        String command = jdbc.query("""
            select message_type from saga_outbox where order_id = ? and event_id = ?
            """, rs -> rs.next() ? rs.getString(1) : null, message.orderId(), message.causationId());
        if (command == null) {
            throw new IllegalArgumentException("Resposta sem comando correspondente.");
        }
        boolean valid = switch (message.type()) {
            case INVENTORY_RESERVED, INVENTORY_REJECTED -> command.equals(Type.RESERVE.name());
            case PAYMENT_PENDING, PAYMENT_REJECTED, PAYMENT_APPROVED, PAYMENT_REFUNDED -> command.equals(Type.REGISTER_PAYMENT.name());
            case INVENTORY_CONFIRMED, INVENTORY_CONFIRMATION_FAILED -> command.equals(Type.CONFIRM.name());
            case PAYMENT_CANCELLED -> command.equals(Type.CANCEL_PAYMENT.name());
            case INVENTORY_RELEASED -> command.equals(Type.RELEASE.name());
            case COMPENSATION_BLOCKED -> command.equals(Type.CANCEL_PAYMENT.name()) || command.equals(Type.RELEASE.name());
            default -> false;
        };
        if (!valid) {
            throw new IllegalArgumentException("Resposta incompatível com o comando.");
        }
        String latest = jdbc.queryForObject("""
            select event_id from saga_outbox where order_id = ? and message_type = ?
            order by id desc limit 1
            """, String.class, message.orderId(), command);
        return message.causationId().equals(latest);
    }

    private Order requireOrder(String id) {
        return orders.findById(id)
            .orElseThrow(() -> new NotFoundException("Pedido não encontrado."));
    }

    private JwtAuthenticationToken authenticatedIdentity() {
        var authentication = SecurityContextHolder.getContext().getAuthentication();
        return authentication instanceof JwtAuthenticationToken jwt ? jwt : null;
    }

    private void requireOwner(Order order) {
        JwtAuthenticationToken identity = authenticatedIdentity();
        if (identity == null || isAdmin(identity)) {
            return;
        }
        if (!isCustomer(identity) || !order.isIdentityBound() || !identity.getToken().getSubject().equals(order.getCustomerId())) {
            throw new NotFoundException("Pedido não encontrado.");
        }
    }

    private boolean isCustomer(JwtAuthenticationToken identity) {
        String clientId = identity.getToken().getClaimAsString("client_id");
        String subject = identity.getToken().getSubject();
        return clientId != null && customerClients.contains(clientId) &&
            subject != null && !subject.isBlank() && subject.length() <= 100 && !clientId.equals(subject);
    }

    private boolean isAdmin(JwtAuthenticationToken identity) {
        return identity.getAuthorities().stream()
            .anyMatch(authority -> authority.getAuthority().equals("SCOPE_orders.admin"));
    }

    private UUID addressId(AddressSnapshot address) {
        return address == null ? null : address.addressId();
    }

    private void enqueue(Order order, Type type) {
        var items = order.getItems().stream()
            .map(item -> new SagaMessage.Item(item.getProductId(), item.getQuantity())).toList();
        String topic = switch (type) {
            case RESERVE, RELEASE, CONFIRM -> SagaMessage.INVENTORY_TOPIC;
            case REGISTER_PAYMENT, CANCEL_PAYMENT -> SagaMessage.PAYMENT_TOPIC;
            default -> throw new IllegalArgumentException("Comando inválido.");
        };
        String buyer = type == Type.REGISTER_PAYMENT && order.isIdentityBound() ? order.getCustomerId() : null;
        outbox.enqueue(topic, SagaMessage.create(order.getId(), type, items,
            order.getTotalAmount(), order.getPaymentMethod().name(), buyer));
    }

    private Instant publishedAt(Order order) {
        if (!order.isSagaManaged()) {
            return order.getCreationPublishedAt();
        }
        return jdbc.query("""
            select published_at from saga_outbox
            where order_id = ? and message_type = 'RESERVE'
            order by id limit 1
            """, rs -> {
                if (!rs.next()) {
                    return order.getCreationPublishedAt();
                }
                var timestamp = rs.getTimestamp(1);
                return timestamp == null ? null : timestamp.toInstant();
            }, order.getId());
    }

    private OrderResDTO toResponse(Order order) {

        List<OrderItemResDTO> items = order.getItems()
            .stream()
            .map(this::toItemResponse)
            .toList();

        return new OrderResDTO(
            order.getId(),
            items,
            order.getTotalAmount(),
            order.getPaymentMethod(),
            order.getStatus(),
            order.getCreatedAt(),
            order.getUpdatedAt(),
            order.getCustomerId(),
            "BRL",
            publishedAt(order),
            order.getFailureReason(),
            order.getShippingAddress(),
            order.getBillingAddress(),
            order.getPricing()
        );
    }

    private OrderItemResDTO toItemResponse(OrderItem item) {

        return new OrderItemResDTO(
            item.getId(),
            item.getProductId(),
            item.getQuantity(),
            item.getUnitPrice(),
            item.getSubtotal(),
            item.getProductName(),
            item.getSku()
        );
    }
}
