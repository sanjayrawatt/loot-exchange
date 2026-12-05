package io.github.sanjayrawatt.loot.market.saga;

import io.github.sanjayrawatt.loot.market.TestcontainersConfiguration;
import io.github.sanjayrawatt.loot.market.domain.OfferSide;
import io.github.sanjayrawatt.loot.market.domain.OfferStatus;
import io.github.sanjayrawatt.loot.market.domain.TradeOffer;
import io.github.sanjayrawatt.loot.market.service.ConflictException;
import org.junit.jupiter.api.Test;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;

import java.time.Duration;
import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.awaitility.Awaitility.await;

@Import(TestcontainersConfiguration.class)
@SpringBootTest(properties = {"market.offer-ttl=2s", "market.retry-base=1s", "market.deadline-scan-interval=200ms"})
class OfferExpiryTest extends OfferTestSupport {

    @Test
    void unansweredOfferExpiresAndReturnsTheItems() {
        TradeOffer offer = propose("rahul", List.of(UUID.randomUUID()), 50, "priya", List.of(UUID.randomUUID()), 0);
        reserveSide(offer, OfferSide.PROPOSER);

        await().atMost(Duration.ofSeconds(15)).untilAsserted(() ->
                assertThat(status(offer)).isIn(OfferStatus.RELEASING, OfferStatus.CANCELLED));
        assertThat(reload(offer).getReason()).isEqualTo("offer expired");
        assertThatThrownBy(() -> offerService.accept(offer.getOfferId(), "priya")).isInstanceOf(ConflictException.class);
    }
}
