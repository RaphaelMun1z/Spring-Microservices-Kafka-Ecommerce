package io.github.ecommerce.order_service;

import io.github.ecommerce.order_service.entities.Order;
import io.github.ecommerce.order_service.entities.OrderItem;
import io.github.ecommerce.order_service.exceptions.models.BusinessException;
import io.github.ecommerce.order_service.enums.*;
import java.math.BigDecimal;
import java.util.List;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class OrderDomainTests {
    @Test
    void finishesOnlyAfterPaymentAndInventoryAndHandlesFullRefund() {
        Order order = new Order(List.of(new OrderItem("P1", 1, BigDecimal.TEN)), PaymentMethodEnum.PIX, "C1", null);
        order.startSaga();
        assertTrue(order.inventoryReserved());
        order.paymentPending();
        order.inventoryConfirmed();
        assertEquals(OrderStatusEnum.AWAITING_PAYMENT, order.getStatus());
        assertTrue(order.paymentApproved());
        assertFalse(order.paymentApproved());
        assertEquals(OrderStatusEnum.PAYMENT_APPROVED, order.getStatus());
        order.inventoryConfirmed();
        assertEquals(OrderStatusEnum.COMPLETED, order.getStatus());
        assertTrue(order.requestRefund());
        assertFalse(order.requestRefund());
        order.paymentRefunded();
        assertEquals(OrderStatusEnum.REFUNDED, order.getStatus());
        assertFalse(order.paymentApproved());
    }

    @Test
    void failedConfirmationCompensatesAndLateApprovalDoesNotCompleteCancelledOrder() {
        Order order = new Order(List.of(new OrderItem("P1", 1, BigDecimal.TEN)), PaymentMethodEnum.PIX, "C1", null);
        order.inventoryReserved();
        order.paymentPending();
        assertTrue(order.paymentApproved());
        assertTrue(order.inventoryConfirmationFailed());
        assertFalse(order.paymentApproved());
        order.inventoryConfirmed();
        assertEquals(OrderStatusEnum.CANCELLATION_REQUESTED, order.getStatus());
        order.compensationCompleted();
        assertEquals(OrderStatusEnum.FAILED, order.getStatus());
    }

    @Test
    void externalRefundDuringInventoryConfirmationWaitsForInventoryResult() {
        for (boolean confirmed : List.of(true, false)) {
            Order order = new Order(List.of(new OrderItem("P1", 1, BigDecimal.TEN)), PaymentMethodEnum.PIX, "C1", null);
            order.inventoryReserved();
            order.paymentPending();
            assertTrue(order.paymentApproved());
            order.paymentRefunded();
            assertEquals(OrderStatusEnum.REFUND_PENDING_INVENTORY, order.getStatus());
            if (confirmed) {
                order.inventoryConfirmed();
            } else {
                assertTrue(order.inventoryConfirmationFailed());
                assertEquals(OrderStatusEnum.CANCELLATION_REQUESTED, order.getStatus());
                order.compensationCompleted();
            }
            assertEquals(OrderStatusEnum.REFUNDED, order.getStatus());
        }
    }
    @Test
    void waitsForPaymentAndRejectsLateTransitionsDuringCompensation() {
        Order order = new Order(List.of(new OrderItem("P1", 1, BigDecimal.TEN)),
            PaymentMethodEnum.PIX, "C1", null);
        assertTrue(order.inventoryReserved());
        assertFalse(order.inventoryReserved());
        order.paymentPending();
        assertEquals(OrderStatusEnum.AWAITING_PAYMENT, order.getStatus());
        order.requestCancellation();
        order.paymentPending();
        order.compensationBlocked();
        assertEquals(OrderStatusEnum.CANCELLATION_BLOCKED, order.getStatus());
        order.requestCancellation();
        order.compensationCompleted();
        assertEquals(OrderStatusEnum.CANCELLED, order.getStatus());
        assertFalse(order.inventoryReserved());
    }

    @Test
    void recordsBusinessFailureOnlyAfterCompensation() {
        Order order = new Order(List.of(new OrderItem("P1", 1, BigDecimal.TEN)),
            PaymentMethodEnum.PIX, null, null);
        assertTrue(order.reject("INVENTORY_REJECTED"));
        assertEquals(OrderStatusEnum.CANCELLATION_REQUESTED, order.getStatus());
        order.compensationCompleted();
        assertEquals(OrderStatusEnum.FAILED, order.getStatus());
        assertEquals("INVENTORY_REJECTED", order.getFailureReason());
    }
    @Test
    void calculatesExactTotalAndRequestsCancellationWithoutClaimingCompensation() {
        Order order = new Order(List.of(new OrderItem("P1", 3, new BigDecimal("0.10"))),
            PaymentMethodEnum.PIX, "C1", "KEY");
        assertEquals(new BigDecimal("0.30"), order.getTotalAmount());
        order.requestCancellation();
        var updated = order.getUpdatedAt();
        order.requestCancellation();
        assertEquals(OrderStatusEnum.CANCELLATION_REQUESTED, order.getStatus());
        assertEquals(updated, order.getUpdatedAt());
    }

    @Test
    void rejectsInvalidPriceQuantityAndTotal() {
        assertThrows(BusinessException.class, () -> new OrderItem("P1", 1, new BigDecimal("1.001")));
        assertThrows(BusinessException.class, () -> new OrderItem("P1", 0, BigDecimal.ONE));
        assertThrows(BusinessException.class, () -> new Order(
            List.of(new OrderItem("P1", 2, new BigDecimal("999999999999.99"))),
            PaymentMethodEnum.PIX, "C1", "KEY"));
        assertThrows(BusinessException.class, () -> new Order(
            List.of(new OrderItem("P1", Integer.MAX_VALUE, new BigDecimal("0.01")),
                new OrderItem("P1", 1, new BigDecimal("0.01"))),
            PaymentMethodEnum.PIX, null, null));
    }
}
