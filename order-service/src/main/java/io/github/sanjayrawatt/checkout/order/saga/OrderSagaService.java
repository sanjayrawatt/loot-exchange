package io.github.sanjayrawatt.checkout.order.saga;

import io.github.sanjayrawatt.checkout.contracts.InventoryReply;
import io.github.sanjayrawatt.checkout.contracts.Message;
import io.github.sanjayrawatt.checkout.contracts.PaymentReply;
import io.github.sanjayrawatt.checkout.messaging.Inbox;
import io.github.sanjayrawatt.checkout.order.domain.Order;
import io.github.sanjayrawatt.checkout.order.domain.OrderRepository;
import io.github.sanjayrawatt.checkout.order.domain.OrderStatus;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Clock;
import java.time.Instant;
import java.util.List;
import java.util.UUID;
import java.util.function.BiFunction;

@Service
public class OrderSagaService {

    private static final Logger log = LoggerFactory.getLogger(OrderSagaService.class);
    private static final int DEADLINE_BATCH = 100;

    private final Inbox inbox;
    private final OrderRepository orders;
    private final CheckoutSaga saga;
    private final SagaRecorder recorder;
    private final SagaMetrics metrics;
    private final Clock clock;

    public OrderSagaService(Inbox inbox, OrderRepository orders, CheckoutSaga saga, SagaRecorder recorder,
                            SagaMetrics metrics, Clock clock) {
        this.inbox = inbox;
        this.orders = orders;
        this.saga = saga;
        this.recorder = recorder;
        this.metrics = metrics;
        this.clock = clock;
    }

    @Transactional
    public void onInventoryReply(InventoryReply reply) {
        apply(reply, (order, now) -> saga.on(order, reply, now));
    }

    @Transactional
    public void onPaymentReply(PaymentReply reply) {
        apply(reply, (order, now) -> saga.on(order, reply, now));
    }

    @Transactional
    public int processDeadlines() {
        Instant now = clock.instant();
        List<UUID> due = orders.lockDueIds(now, DEADLINE_BATCH);
        for (UUID id : due) {
            Order order = orders.lockById(id).orElseThrow();
            OrderStatus before = order.getStatus();
            recorder.record(order, saga.onDeadline(order, now), now);
            metrics.afterCommit(order, before);
        }
        return due.size();
    }

    private void apply(Message reply, BiFunction<Order, Instant, SagaStep> transition) {
        if (!inbox.firstDelivery(reply.messageId())) {
            return;
        }
        var order = orders.lockById(reply.orderId());
        if (order.isEmpty()) {
            log.warn("reply {} for unknown order {}", reply.getClass().getSimpleName(), reply.orderId());
            return;
        }
        Instant now = clock.instant();
        OrderStatus before = order.get().getStatus();
        recorder.record(order.get(), transition.apply(order.get(), now), now);
        metrics.afterCommit(order.get(), before);
    }
}
