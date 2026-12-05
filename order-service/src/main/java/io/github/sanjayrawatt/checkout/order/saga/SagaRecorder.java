package io.github.sanjayrawatt.checkout.order.saga;

import io.github.sanjayrawatt.checkout.contracts.InventoryCommand;
import io.github.sanjayrawatt.checkout.contracts.PaymentCommand;
import io.github.sanjayrawatt.checkout.contracts.Topics;
import io.github.sanjayrawatt.checkout.messaging.Outbox;
import io.github.sanjayrawatt.checkout.order.domain.Order;
import io.github.sanjayrawatt.checkout.order.domain.OrderEvent;
import io.github.sanjayrawatt.checkout.order.domain.OrderEventRepository;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;

@Component
public class SagaRecorder {

    private static final Logger log = LoggerFactory.getLogger(SagaRecorder.class);

    private final Outbox outbox;
    private final OrderEventRepository events;

    public SagaRecorder(Outbox outbox, OrderEventRepository events) {
        this.outbox = outbox;
        this.events = events;
    }

    @Transactional(propagation = Propagation.MANDATORY)
    public void record(Order order, SagaStep step, Instant now) {
        if (step.ignored()) {
            log.info("order {}: {}", order.getId(), step.description());
            return;
        }
        for (InventoryCommand command : step.inventoryCommands()) {
            outbox.enqueue(Topics.INVENTORY_COMMANDS, InventoryCommand.class, command);
        }
        for (PaymentCommand command : step.paymentCommands()) {
            outbox.enqueue(Topics.PAYMENT_COMMANDS, PaymentCommand.class, command);
        }
        events.save(new OrderEvent(order.getId(), now, step.description(), order.getStatus()));
    }
}
