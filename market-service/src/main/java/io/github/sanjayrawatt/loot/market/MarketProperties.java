package io.github.sanjayrawatt.loot.market;

import org.springframework.boot.context.properties.ConfigurationProperties;

import java.time.Duration;

@ConfigurationProperties("market")
public record MarketProperties(Duration stepTimeout, Duration retryBase, Integer feeBps, Duration offerTtl) {

    private static final Duration MAX_RETRY = Duration.ofMinutes(5);

    public MarketProperties {
        if (stepTimeout == null) {
            stepTimeout = Duration.ofSeconds(30);
        }
        if (retryBase == null) {
            retryBase = Duration.ofSeconds(10);
        }
        if (offerTtl == null) {
            offerTtl = Duration.ofHours(24);
        }
        if (feeBps == null) {
            feeBps = 500;
        }
        if (feeBps < 0 || feeBps > 10_000) {
            throw new IllegalArgumentException("feeBps must be between 0 and 10000");
        }
    }

    public Duration retryDelay(int attempt) {
        Duration delay = retryBase.multipliedBy(1L << Math.min(attempt, 10));
        return delay.compareTo(MAX_RETRY) > 0 ? MAX_RETRY : delay;
    }
}
