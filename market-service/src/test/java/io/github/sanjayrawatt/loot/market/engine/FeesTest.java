package io.github.sanjayrawatt.loot.market.engine;

import io.github.sanjayrawatt.loot.market.MarketProperties;
import org.junit.jupiter.api.Test;

import java.time.Duration;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class FeesTest {

    @Test
    void feeIsBasisPointsRoundedDown() {
        assertThat(Fees.feeFor(500, 500)).isEqualTo(25);
        assertThat(Fees.feeFor(19, 500)).isZero();
        assertThat(Fees.feeFor(1_000_000_000L, 500)).isEqualTo(50_000_000L);
    }

    @Test
    void retryDelayDoublesAndIsCapped() {
        var props = new MarketProperties(Duration.ofSeconds(30), Duration.ofSeconds(10), 500, null);

        assertThat(props.retryDelay(0)).isEqualTo(Duration.ofSeconds(10));
        assertThat(props.retryDelay(2)).isEqualTo(Duration.ofSeconds(40));
        assertThat(props.retryDelay(30)).isEqualTo(Duration.ofMinutes(5));
    }

    @Test
    void rejectsFeeAboveHundredPercent() {
        assertThatThrownBy(() -> new MarketProperties(null, null, 10_001, null)).isInstanceOf(IllegalArgumentException.class);
    }
}
