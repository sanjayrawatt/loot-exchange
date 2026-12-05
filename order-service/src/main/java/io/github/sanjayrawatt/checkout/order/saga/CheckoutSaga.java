package io.github.sanjayrawatt.checkout.order.saga;

import io.github.sanjayrawatt.checkout.contracts.InventoryCommand;
import io.github.sanjayrawatt.checkout.contracts.InventoryCommand.ReleaseStock;
import io.github.sanjayrawatt.checkout.contracts.InventoryCommand.ReserveStock;
import io.github.sanjayrawatt.checkout.contracts.InventoryReply;
import io.github.sanjayrawatt.checkout.contracts.PaymentCommand;
import io.github.sanjayrawatt.checkout.contracts.PaymentCommand.ChargePayment;
import io.github.sanjayrawatt.checkout.contracts.PaymentCommand.RefundPayment;
import io.github.sanjayrawatt.checkout.contracts.PaymentReply;
import io.github.sanjayrawatt.checkout.order.domain.Order;
import io.github.sanjayrawatt.checkout.order.domain.OrderStatus;

import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

public class CheckoutSaga {

    private static final Duration MAX_RETRY_DELAY = Duration.ofMinutes(5);

    private final Duration stepTimeout;
    private final Duration compensationRetry;

    public CheckoutSaga(SagaProperties properties) {
        this.stepTimeout = properties.stepTimeout();
        this.compensationRetry = properties.compensationRetry();
    }

    public SagaStep start(Order order, Instant now) {
        order.awaitStock(now.plus(stepTimeout));
        var lines = order.getItems().stream()
                .map(i -> new InventoryCommand.Line(i.getProductId(), i.getQuantity()))
                .toList();
        return SagaStep.applied("order placed, reserving stock",
                List.of(new ReserveStock(UUID.randomUUID(), order.getId(), lines)), List.of());
    }

    public SagaStep on(Order order, InventoryReply reply, Instant now) {
        return switch (reply) {
            case InventoryReply.StockReserved r -> order.onStockReserved(now, now.plus(stepTimeout))
                    ? SagaStep.applied("stock reserved, charging payment", List.of(), List.of(
                            new ChargePayment(UUID.randomUUID(), order.getId(), order.getCustomerId(),
                                    order.getTotalPaise())))
                    : ignored(order, "StockReserved");
            case InventoryReply.StockRejected r -> order.onStockRejected(r.reason(), now)
                    ? SagaStep.applied("stock rejected: " + r.reason(), List.of(), List.of())
                    : ignored(order, "StockRejected");
            case InventoryReply.StockReleased r -> order.onStockReleased(now)
                    ? SagaStep.applied("stock released", List.of(), List.of())
                    : ignored(order, "StockReleased");
        };
    }

    public SagaStep on(Order order, PaymentReply reply, Instant now) {
        return switch (reply) {
            case PaymentReply.PaymentCharged r -> order.onPaymentCharged(r.paymentId(), now)
                    ? SagaStep.applied("payment charged, order confirmed", List.of(), List.of())
                    : ignored(order, "PaymentCharged");
            case PaymentReply.PaymentDeclined r -> order.onPaymentDeclined(r.reason(), now, now.plus(compensationRetry))
                    ? SagaStep.applied("payment declined: " + r.reason() + ", releasing stock",
                            List.of(new ReleaseStock(UUID.randomUUID(), order.getId())), List.of())
                    : ignored(order, "PaymentDeclined");
            case PaymentReply.PaymentRefunded r -> order.onPaymentRefunded(now)
                    ? SagaStep.applied("payment refunded", List.of(), List.of())
                    : ignored(order, "PaymentRefunded");
        };
    }

    public SagaStep onDeadline(Order order, Instant now) {
        OrderStatus before = order.getStatus();
        int attempt = before == OrderStatus.CANCELLING ? order.getCompensationAttempts() + 1 : 0;
        if (!order.onDeadlinePassed(now, now.plus(retryDelay(attempt)))) {
            return ignored(order, "deadline");
        }
        List<InventoryCommand> inventory = new ArrayList<>();
        List<PaymentCommand> payment = new ArrayList<>();
        if (order.isAwaitingStockRelease()) {
            inventory.add(new ReleaseStock(UUID.randomUUID(), order.getId()));
        }
        if (order.isAwaitingRefund()) {
            payment.add(new RefundPayment(UUID.randomUUID(), order.getId()));
        }
        String description = before == OrderStatus.CANCELLING
                ? "compensation not acknowledged yet, sending again"
                : order.getCancelReason() + ", compensating";
        return SagaStep.applied(description, inventory, payment);
    }

    Duration retryDelay(int attempt) {
        Duration delay = compensationRetry.multipliedBy(1L << Math.min(attempt, 10));
        return delay.compareTo(MAX_RETRY_DELAY) > 0 ? MAX_RETRY_DELAY : delay;
    }

    private static SagaStep ignored(Order order, String reply) {
        return SagaStep.ignored("ignored " + reply + " in state " + order.getStatus());
    }
}
