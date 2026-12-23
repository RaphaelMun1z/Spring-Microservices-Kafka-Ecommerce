package io.github.ecommerce.payment_service.services;

import io.github.ecommerce.payment_service.dtos.req.ProcessPaymentReqDTO;
import io.github.ecommerce.payment_service.dtos.res.PaymentResDTO;
import io.github.ecommerce.payment_service.entities.Payment;
import io.github.ecommerce.payment_service.exceptions.models.DuplicatedResourceException;
import io.github.ecommerce.payment_service.exceptions.models.NotFoundException;
import io.github.ecommerce.payment_service.repositories.PaymentRepository;
import io.github.ecommerce.payment_service.enums.PaymentMethodEnum;
import io.github.ecommerce.payment_service.enums.PaymentStatusEnum;
import io.github.ecommerce.payment_service.exceptions.models.BusinessException;
import io.github.ecommerce.payment_service.messaging.SagaOutbox;
import io.github.ecommerce.payment_service.messaging.events.SagaMessage;
import io.github.ecommerce.payment_service.messaging.events.SagaMessage.Type;
import io.github.ecommerce.payment_service.integration.mercadopago.MercadoPagoConfig;
import jakarta.validation.Valid;
import jakarta.validation.Validator;
import org.springframework.stereotype.Service;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.validation.annotation.Validated;

@Service
@Validated
public class PaymentService {
    private final PaymentRepository payments;
    private final JdbcTemplate jdbc;
    private final SagaOutbox outbox;
    private final Validator validator;
    private final MercadoPagoConfig mercadoPago;

    public PaymentService(PaymentRepository payments, JdbcTemplate jdbc, SagaOutbox outbox, Validator validator,
                          MercadoPagoConfig mercadoPago) {
        this.payments = payments;
        this.jdbc = jdbc;
        this.outbox = outbox;
        this.validator = validator;
        this.mercadoPago = mercadoPago;
    }

    @Transactional
    public PaymentResDTO processPayment(@Valid ProcessPaymentReqDTO request) {
        lockOrderKey(request.orderId());
        return toResponse(register(request));
    }

    private Payment register(ProcessPaymentReqDTO request) {
        var existing = payments.lockByOrderId(request.orderId());
        if (existing.isPresent()) {
            var payment = existing.get();
            if (!matches(payment, request)) {
                throw new DuplicatedResourceException("Pedido já possui um pagamento com dados diferentes.");
            }
            return payment;
        }
        if (Boolean.TRUE.equals(jdbc.queryForObject(
            "select exists(select 1 from saga_closed_orders where order_id = ?)", Boolean.class, request.orderId()))) {
            throw new BusinessException("Pedido encerrado.");
        }
        return payments.saveAndFlush(new Payment(request.orderId(), request.amount(), request.method()));
    }

    @Transactional
    public void consume(SagaMessage message) {
        if (message.causationId() != null) {
            throw new IllegalArgumentException("Comando não pode ser uma resposta.");
        }
        if (message.type() != Type.REGISTER_PAYMENT && message.type() != Type.CANCEL_PAYMENT) {
            throw new IllegalArgumentException("Comando não reconhecido pelo Payment.");
        }
        if (message.paymentMethod() == null) {
            throw new IllegalArgumentException("Método de pagamento ausente.");
        }
        var request = new ProcessPaymentReqDTO(message.orderId(), message.amount(),
            PaymentMethodEnum.valueOf(message.paymentMethod()));
        if (!validator.validate(request).isEmpty()) {
            throw new IllegalArgumentException("Dados de pagamento inválidos.");
        }
        if (!outbox.accept(message)) {
            return;
        }
        lockOrderKey(request.orderId());
        Type result = message.type() == Type.REGISTER_PAYMENT ? registerForSaga(request, message) : cancelForSaga(request, message);
        if (result != null) outbox.enqueue(SagaMessage.ORDER_TOPIC, message.reply(result));
    }

    private Type registerForSaga(ProcessPaymentReqDTO request, SagaMessage message) {
        if (mercadoPago.enabled() && request.method() != PaymentMethodEnum.PIX &&
            request.method() != PaymentMethodEnum.CREDIT_CARD) return Type.PAYMENT_REJECTED;
        try {
            Payment payment = register(request);
            if (payment.getStatus() != PaymentStatusEnum.PENDING) {
                return Type.PAYMENT_REJECTED;
            }
            payment.registerSaga(message.eventId(), message.buyerSubject());
            return Type.PAYMENT_PENDING;
        } catch (BusinessException | DuplicatedResourceException e) {
            return Type.PAYMENT_REJECTED;
        }
    }

    private Type cancelForSaga(ProcessPaymentReqDTO request, SagaMessage message) {
        var existing = payments.lockByOrderId(request.orderId());
        if (existing.isPresent()) {
            Payment payment = existing.get();
            if (!matches(payment, request)) {
                return Type.COMPENSATION_BLOCKED;
            }
            if (payment.getCheckoutStartedAt() != null &&
                (payment.getStatus() == PaymentStatusEnum.PENDING || payment.getStatus() == PaymentStatusEnum.COMPLETED)) {
                payment.requestProviderCancellation(message.eventId());
                return null;
            }
            if (payment.getStatus() == PaymentStatusEnum.COMPLETED) return Type.COMPENSATION_BLOCKED;
            payment.startSaga();
            if (payment.getStatus() == PaymentStatusEnum.PENDING) {
                payment.cancelPending();
            }
        }
        jdbc.update("insert into saga_closed_orders(order_id) values (?) on conflict do nothing", request.orderId());
        return Type.PAYMENT_CANCELLED;
    }

    private boolean matches(Payment payment, ProcessPaymentReqDTO request) {
        return payment.getAmount().compareTo(request.amount()) == 0 && payment.getMethod() == request.method();
    }

    @Transactional(readOnly = true)
    public PaymentResDTO findByOrderId(String orderId) {
        return toResponse(payments.findByOrderId(orderId)
            .orElseThrow(() -> new NotFoundException("Pagamento não encontrado.")));
    }

    @Transactional
    public PaymentResDTO cancel(String orderId) {
        lockOrderKey(orderId);
        Payment payment = payments.lockByOrderId(orderId)
            .orElseThrow(() -> new NotFoundException("Pagamento não encontrado."));
        if (payment.isSagaManaged()) {
            throw new BusinessException("Pagamento gerenciado pelo pedido. Utilize o fluxo do pedido.");
        }
        payment.cancelPending();
        return toResponse(payment);
    }

    private void lockOrderKey(String orderId) {
        jdbc.query("select pg_advisory_xact_lock(hashtextextended(?, 0))", rs -> null, orderId);
    }

    private PaymentResDTO toResponse(Payment payment) {
        return new PaymentResDTO(payment.getId(), payment.getOrderId(), payment.getAmount(),
            payment.getMethod(), payment.getStatus(), payment.getCreatedAt(), payment.getUpdatedAt());
    }
}
