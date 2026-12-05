package io.github.sanjayrawatt.checkout.order.saga;

import io.github.sanjayrawatt.checkout.contracts.InventoryCommand;
import io.github.sanjayrawatt.checkout.contracts.InventoryReply;
import io.github.sanjayrawatt.checkout.contracts.PaymentCommand;
import io.github.sanjayrawatt.checkout.contracts.PaymentReply;
import io.github.sanjayrawatt.checkout.order.domain.Order;
import io.github.sanjayrawatt.checkout.order.domain.OrderStatus;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

class CheckoutSagaTest {

    private static final Instant T0 = Instant.parse("2026-12-05T10:00:00Z");

    private final CheckoutSaga saga = new CheckoutSaga(new SagaProperties(Duration.ofSeconds(30), Duration.ofSeconds(10)));
    private Order order;

    @BeforeEach
    void setUp() {
        order = Order.place("c1", "k1", "h".repeat(64), List.of(new Order.NewItem("p1", 2, 250)), T0);
        saga.start(order, T0);
    }

    private InventoryReply.StockReserved reserved() {
        return new InventoryReply.StockReserved(UUID.randomUUID(), order.getId());
    }

    private void toStockReserved() {
        saga.on(order, reserved(), T0.plusSeconds(1));
    }

    @Test
    void startSendsReserveStockAndSetsDeadline() {
        Order fresh = Order.place("c1", "k2", "h".repeat(64), List.of(new Order.NewItem("p1", 2, 250)), T0);

        SagaStep step = saga.start(fresh, T0);

        assertThat(step.inventoryCommands()).singleElement().isInstanceOf(InventoryCommand.ReserveStock.class);
        assertThat(fresh.getDeadlineAt()).isEqualTo(T0.plusSeconds(30));
    }

    @Test
    void happyPathEndsConfirmed() {
        SagaStep afterStock = saga.on(order, reserved(), T0.plusSeconds(1));

        assertThat(order.getStatus()).isEqualTo(OrderStatus.STOCK_RESERVED);
        assertThat(afterStock.paymentCommands()).singleElement()
                .isInstanceOfSatisfying(PaymentCommand.ChargePayment.class,
                        c -> assertThat(c.amountPaise()).isEqualTo(500));

        UUID paymentId = UUID.randomUUID();
        SagaStep afterPay = saga.on(order, new PaymentReply.PaymentCharged(UUID.randomUUID(), order.getId(), paymentId),
                T0.plusSeconds(2));

        assertThat(order.getStatus()).isEqualTo(OrderStatus.CONFIRMED);
        assertThat(order.getPaymentId()).isEqualTo(paymentId);
        assertThat(order.getDeadlineAt()).isNull();
        assertThat(afterPay.inventoryCommands()).isEmpty();
        assertThat(afterPay.paymentCommands()).isEmpty();
    }

    @Test
    void stockRejectedCancelsWithoutCompensation() {
        SagaStep step = saga.on(order, new InventoryReply.StockRejected(UUID.randomUUID(), order.getId(), "no stock"),
                T0.plusSeconds(1));

        assertThat(order.getStatus()).isEqualTo(OrderStatus.CANCELLED);
        assertThat(order.getCancelReason()).isEqualTo("no stock");
        assertThat(step.inventoryCommands()).isEmpty();
    }

    @Test
    void paymentDeclinedReleasesStockThenCancels() {
        toStockReserved();

        SagaStep step = saga.on(order, new PaymentReply.PaymentDeclined(UUID.randomUUID(), order.getId(), "funds"),
                T0.plusSeconds(2));

        assertThat(order.getStatus()).isEqualTo(OrderStatus.CANCELLING);
        assertThat(step.inventoryCommands()).singleElement().isInstanceOf(InventoryCommand.ReleaseStock.class);

        saga.on(order, new InventoryReply.StockReleased(UUID.randomUUID(), order.getId()), T0.plusSeconds(3));

        assertThat(order.getStatus()).isEqualTo(OrderStatus.CANCELLED);
    }

    @Test
    void timeoutWhileWaitingForStockReleasesStock() {
        SagaStep step = saga.onDeadline(order, T0.plusSeconds(31));

        assertThat(order.getStatus()).isEqualTo(OrderStatus.CANCELLING);
        assertThat(order.getCancelReason()).contains("stock");
        assertThat(step.inventoryCommands()).singleElement().isInstanceOf(InventoryCommand.ReleaseStock.class);
        assertThat(step.paymentCommands()).isEmpty();
    }

    @Test
    void timeoutWhileWaitingForPaymentRefundsAndReleasesAndNeedsBothAcks() {
        toStockReserved();

        SagaStep step = saga.onDeadline(order, T0.plusSeconds(40));

        assertThat(step.inventoryCommands()).singleElement().isInstanceOf(InventoryCommand.ReleaseStock.class);
        assertThat(step.paymentCommands()).singleElement().isInstanceOf(PaymentCommand.RefundPayment.class);

        saga.on(order, new InventoryReply.StockReleased(UUID.randomUUID(), order.getId()), T0.plusSeconds(41));
        assertThat(order.getStatus()).isEqualTo(OrderStatus.CANCELLING);

        saga.on(order, new PaymentReply.PaymentRefunded(UUID.randomUUID(), order.getId()), T0.plusSeconds(42));
        assertThat(order.getStatus()).isEqualTo(OrderStatus.CANCELLED);
    }

    @Test
    void lateChargeAfterTimeoutDoesNotConfirm() {
        toStockReserved();
        saga.onDeadline(order, T0.plusSeconds(40));

        SagaStep step = saga.on(order, new PaymentReply.PaymentCharged(UUID.randomUUID(), order.getId(), UUID.randomUUID()),
                T0.plusSeconds(41));

        assertThat(step.ignored()).isTrue();
        assertThat(order.getStatus()).isEqualTo(OrderStatus.CANCELLING);
    }

    @Test
    void unacknowledgedCompensationIsSentAgainWithBackoff() {
        saga.onDeadline(order, T0.plusSeconds(31));
        assertThat(order.getDeadlineAt()).isEqualTo(T0.plusSeconds(31 + 10));

        SagaStep retry = saga.onDeadline(order, T0.plusSeconds(100));

        assertThat(retry.ignored()).isFalse();
        assertThat(retry.inventoryCommands()).singleElement().isInstanceOf(InventoryCommand.ReleaseStock.class);
        assertThat(order.getCompensationAttempts()).isEqualTo(1);
        assertThat(order.getDeadlineAt()).isEqualTo(T0.plusSeconds(100 + 20));
    }

    @Test
    void retryDelayDoublesAndIsCapped() {
        assertThat(saga.retryDelay(0)).isEqualTo(Duration.ofSeconds(10));
        assertThat(saga.retryDelay(1)).isEqualTo(Duration.ofSeconds(20));
        assertThat(saga.retryDelay(2)).isEqualTo(Duration.ofSeconds(40));
        assertThat(saga.retryDelay(5)).isEqualTo(Duration.ofMinutes(5));
        assertThat(saga.retryDelay(60)).isEqualTo(Duration.ofMinutes(5));
    }

    @Test
    void duplicateOrLateRepliesInFinalStateAreIgnored() {
        toStockReserved();
        saga.on(order, new PaymentReply.PaymentCharged(UUID.randomUUID(), order.getId(), UUID.randomUUID()), T0);

        assertThat(saga.on(order, reserved(), T0).ignored()).isTrue();
        assertThat(saga.onDeadline(order, T0.plusSeconds(100)).ignored()).isTrue();
        assertThat(order.getStatus()).isEqualTo(OrderStatus.CONFIRMED);
    }
}
