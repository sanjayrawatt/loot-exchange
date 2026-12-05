package io.github.sanjayrawatt.loot.market.saga;

import io.github.sanjayrawatt.loot.contracts.ItemCommand;
import io.github.sanjayrawatt.loot.contracts.WalletCommand;
import io.github.sanjayrawatt.loot.market.TestcontainersConfiguration;
import io.github.sanjayrawatt.loot.market.domain.Listing;
import io.github.sanjayrawatt.loot.market.domain.ListingStatus;
import io.github.sanjayrawatt.loot.market.domain.Trade;
import org.junit.jupiter.api.Test;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;

import java.time.Duration;

import static org.assertj.core.api.Assertions.assertThat;
import static org.awaitility.Awaitility.await;

@Import(TestcontainersConfiguration.class)
@SpringBootTest(properties = {"market.step-timeout=1s", "market.retry-base=1s", "market.deadline-scan-interval=200ms"})
class DeadlineTest extends MarketTestSupport {

    @Test
    void listingWithNoEscrowReplyIsCancelledAndReleased() {
        Listing listing = pendingListing("alice", 400);

        await().atMost(Duration.ofSeconds(15)).untilAsserted(() -> {
            assertThat(reload(listing).getStatus()).isEqualTo(ListingStatus.CANCELLING);
            assertThat(itemCommands(listing.getListingId())).anyMatch(c -> c instanceof ItemCommand.ReleaseEscrow);
        });
    }

    @Test
    void unacknowledgedSettlementIsSentAgain() {
        openListing("alice", 300);
        openBid("bob", 300);
        Trade trade = tradesOfType().getFirst();

        await().atMost(Duration.ofSeconds(15)).untilAsserted(() -> {
            assertThat(itemCommands(trade.getTradeId())).hasSizeGreaterThanOrEqualTo(2);
            assertThat(walletCommands(trade.getTradeId())).hasSizeGreaterThanOrEqualTo(2)
                    .allMatch(c -> c instanceof WalletCommand.CaptureHold);
        });
    }
}
