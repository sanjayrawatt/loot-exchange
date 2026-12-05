package io.github.sanjayrawatt.checkout.order.saga;

import io.github.sanjayrawatt.checkout.order.domain.Order;
import io.github.sanjayrawatt.checkout.order.domain.OrderStatus;
import io.micrometer.core.instrument.Counter;
import io.micrometer.core.instrument.MeterRegistry;
import io.micrometer.core.instrument.Timer;
import org.springframework.stereotype.Component;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;

import java.time.Duration;
import java.util.Locale;

@Component
public class SagaMetrics {

    private final MeterRegistry registry;

    public SagaMetrics(MeterRegistry registry) {
        this.registry = registry;
    }

    void afterCommit(Order order, OrderStatus before) {
        OrderStatus after = order.getStatus();
        if (before == after) {
            return;
        }
        String outcome = after.name().toLowerCase(Locale.ROOT);
        Duration sinceCreated = Duration.between(order.getCreatedAt(), order.getUpdatedAt());
        Runnable record = () -> {
            Counter.builder("checkout.saga.transitions").tag("to", outcome).register(registry).increment();
            if (after.isFinal()) {
                Timer.builder("checkout.saga.duration")
                        .description("Time from order placed to CONFIRMED or CANCELLED")
                        .tag("outcome", outcome)
                        .publishPercentiles(0.5, 0.95, 0.99)
                        .publishPercentileHistogram()
                        .register(registry)
                        .record(sinceCreated);
            }
        };
        if (TransactionSynchronizationManager.isSynchronizationActive()) {
            TransactionSynchronizationManager.registerSynchronization(new TransactionSynchronization() {
                @Override
                public void afterCommit() {
                    record.run();
                }
            });
        } else {
            record.run();
        }
    }
}
