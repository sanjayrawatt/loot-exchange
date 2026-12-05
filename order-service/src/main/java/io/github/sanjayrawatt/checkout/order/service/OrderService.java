package io.github.sanjayrawatt.checkout.order.service;

import io.github.sanjayrawatt.checkout.order.domain.Order;
import io.github.sanjayrawatt.checkout.order.domain.OrderEvent;
import io.github.sanjayrawatt.checkout.order.domain.OrderEventRepository;
import io.github.sanjayrawatt.checkout.order.domain.OrderRepository;
import io.github.sanjayrawatt.checkout.order.saga.CheckoutSaga;
import io.github.sanjayrawatt.checkout.order.saga.SagaRecorder;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.data.domain.Limit;
import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionTemplate;

import java.time.Clock;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

@Service
public class OrderService {

    private final OrderRepository orders;
    private final OrderEventRepository events;
    private final CheckoutSaga saga;
    private final SagaRecorder recorder;
    private final TransactionTemplate tx;
    private final Clock clock;

    public OrderService(OrderRepository orders, OrderEventRepository events, CheckoutSaga saga,
                        SagaRecorder recorder, TransactionTemplate tx, Clock clock) {
        this.orders = orders;
        this.events = events;
        this.saga = saga;
        this.recorder = recorder;
        this.tx = tx;
        this.clock = clock;
    }

    public PlaceOrderResult placeOrder(PlaceOrderCommand command) {
        String requestHash = RequestHasher.hash(command);

        var existing = findExisting(command);
        if (existing.isPresent()) {
            return replay(existing.get(), command.idempotencyKey(), requestHash);
        }

        Instant now = clock.instant();
        Order order = Order.place(command.customerId(), command.idempotencyKey(), requestHash,
                command.items(), now);
        try {
            Order saved = tx.execute(status -> {
                var step = saga.start(order, now);
                Order o = orders.saveAndFlush(order);
                recorder.record(o, step, now);
                return o;
            });
            return new PlaceOrderResult(saved, true);
        } catch (DataIntegrityViolationException raceLost) {
            Order winner = findExisting(command).orElseThrow(() -> raceLost);
            return replay(winner, command.idempotencyKey(), requestHash);
        }
    }

    public Order getOrder(UUID id) {
        return orders.findWithItemsById(id).orElseThrow(() -> new OrderNotFoundException(id));
    }

    public List<Order> recentOrders(int limit) {
        return orders.findByOrderByCreatedAtDesc(Limit.of(limit));
    }

    public List<OrderEvent> getTimeline(UUID id) {
        if (!orders.existsById(id)) {
            throw new OrderNotFoundException(id);
        }
        return events.findByOrderIdOrderByIdAsc(id);
    }

    private Optional<Order> findExisting(PlaceOrderCommand command) {
        return orders.findByCustomerIdAndIdempotencyKey(command.customerId(), command.idempotencyKey());
    }

    private PlaceOrderResult replay(Order existing, String key, String requestHash) {
        if (!existing.getRequestHash().equals(requestHash)) {
            throw new IdempotencyKeyReusedException(key);
        }
        return new PlaceOrderResult(existing, false);
    }
}
