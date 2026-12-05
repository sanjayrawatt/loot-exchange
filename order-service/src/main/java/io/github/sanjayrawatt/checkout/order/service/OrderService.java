package io.github.sanjayrawatt.checkout.order.service;

import io.github.sanjayrawatt.checkout.contracts.InventoryCommand;
import io.github.sanjayrawatt.checkout.contracts.Topics;
import io.github.sanjayrawatt.checkout.order.domain.Order;
import io.github.sanjayrawatt.checkout.order.domain.OrderRepository;
import io.github.sanjayrawatt.checkout.messaging.Outbox;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionTemplate;

import java.time.Clock;
import java.util.Optional;
import java.util.UUID;

@Service
public class OrderService {

    private final OrderRepository orders;
    private final Outbox outbox;
    private final TransactionTemplate tx;
    private final Clock clock;

    public OrderService(OrderRepository orders, Outbox outbox, TransactionTemplate tx, Clock clock) {
        this.orders = orders;
        this.outbox = outbox;
        this.tx = tx;
        this.clock = clock;
    }

    public PlaceOrderResult placeOrder(PlaceOrderCommand command) {
        String requestHash = RequestHasher.hash(command);

        var existing = findExisting(command);
        if (existing.isPresent()) {
            return replay(existing.get(), command.idempotencyKey(), requestHash);
        }

        Order order = Order.place(command.customerId(), command.idempotencyKey(), requestHash,
                command.items(), clock.instant());
        try {
            Order saved = tx.execute(status -> {
                Order o = orders.saveAndFlush(order);
                outbox.enqueue(Topics.INVENTORY_COMMANDS, InventoryCommand.class, reserveStockFor(o));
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

    private static InventoryCommand reserveStockFor(Order order) {
        var lines = order.getItems().stream()
                .map(i -> new InventoryCommand.Line(i.getProductId(), i.getQuantity()))
                .toList();
        return new InventoryCommand.ReserveStock(UUID.randomUUID(), order.getId(), lines);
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
