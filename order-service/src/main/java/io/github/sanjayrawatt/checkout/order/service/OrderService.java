package io.github.sanjayrawatt.checkout.order.service;

import io.github.sanjayrawatt.checkout.order.domain.Order;
import io.github.sanjayrawatt.checkout.order.domain.OrderRepository;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.stereotype.Service;

import java.time.Clock;
import java.util.Optional;
import java.util.UUID;

@Service
public class OrderService {

    private final OrderRepository orders;
    private final Clock clock;

    public OrderService(OrderRepository orders, Clock clock) {
        this.orders = orders;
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
            return new PlaceOrderResult(orders.saveAndFlush(order), true);
        } catch (DataIntegrityViolationException raceLost) {
            Order winner = findExisting(command).orElseThrow(() -> raceLost);
            return replay(winner, command.idempotencyKey(), requestHash);
        }
    }

    public Order getOrder(UUID id) {
        return orders.findWithItemsById(id).orElseThrow(() -> new OrderNotFoundException(id));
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
