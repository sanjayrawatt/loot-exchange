package io.github.sanjayrawatt.checkout.order.saga;

import org.springframework.boot.context.properties.ConfigurationProperties;

import java.time.Duration;

@ConfigurationProperties("saga")
public record SagaProperties(Duration stepTimeout, Duration compensationRetry) {

    public SagaProperties {
        if (stepTimeout == null) {
            stepTimeout = Duration.ofSeconds(30);
        }
        if (compensationRetry == null) {
            compensationRetry = Duration.ofSeconds(10);
        }
    }
}
