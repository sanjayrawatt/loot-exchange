package io.github.sanjayrawatt.loot.market.saga;

import io.github.sanjayrawatt.loot.market.domain.Trade;
import io.micrometer.core.instrument.Counter;
import io.micrometer.core.instrument.MeterRegistry;
import io.micrometer.core.instrument.Timer;
import org.springframework.stereotype.Component;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;

import java.time.Duration;
import java.util.Locale;

@Component
public class MarketMetrics {

    private final MeterRegistry registry;

    public MarketMetrics(MeterRegistry registry) {
        this.registry = registry;
    }

    void tradeMatched() {
        afterCommit(() -> Counter.builder("market.trades").tag("event", "matched").register(registry).increment());
    }

    void tradeFinished(Trade trade) {
        String outcome = trade.getStatus().name().toLowerCase(Locale.ROOT);
        Duration took = Duration.between(trade.getCreatedAt(), trade.getSettledAt());
        afterCommit(() -> {
            Counter.builder("market.trades").tag("event", outcome).register(registry).increment();
            Timer.builder("market.trade.settlement")
                    .description("Time from match to settled or failed")
                    .tag("outcome", outcome)
                    .publishPercentileHistogram()
                    .register(registry)
                    .record(took);
        });
    }

    private static void afterCommit(Runnable action) {
        if (!TransactionSynchronizationManager.isSynchronizationActive()) {
            action.run();
            return;
        }
        TransactionSynchronizationManager.registerSynchronization(new TransactionSynchronization() {
            @Override
            public void afterCommit() {
                action.run();
            }
        });
    }
}
