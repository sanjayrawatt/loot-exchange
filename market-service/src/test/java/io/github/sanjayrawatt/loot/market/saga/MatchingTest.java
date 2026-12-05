package io.github.sanjayrawatt.loot.market.saga;

import io.github.sanjayrawatt.loot.contracts.ItemCommand;
import io.github.sanjayrawatt.loot.contracts.ItemReply;
import io.github.sanjayrawatt.loot.contracts.WalletCommand;
import io.github.sanjayrawatt.loot.contracts.WalletReply;
import io.github.sanjayrawatt.loot.market.TestcontainersConfiguration;
import io.github.sanjayrawatt.loot.market.domain.BuyOrder;
import io.github.sanjayrawatt.loot.market.domain.BuyOrderStatus;
import io.github.sanjayrawatt.loot.market.domain.Listing;
import io.github.sanjayrawatt.loot.market.domain.ListingStatus;
import io.github.sanjayrawatt.loot.market.domain.Trade;
import io.github.sanjayrawatt.loot.market.domain.TradeStatus;
import io.github.sanjayrawatt.loot.market.service.ConflictException;
import org.junit.jupiter.api.Test;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;

import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

@Import(TestcontainersConfiguration.class)
@SpringBootTest(properties = "market.deadline-scan-interval=1h")
class MatchingTest extends MarketTestSupport {

    @Test
    void placingAListingAsksForEscrowAndABidAsksForAHold() {
        Listing listing = pendingListing("alice", 400);
        BuyOrder order = pendingBid("bob", 500);

        assertThat(itemCommands(listing.getListingId())).singleElement().isInstanceOf(ItemCommand.EscrowItem.class);
        assertThat(walletCommands(order.getBuyOrderId())).singleElement()
                .isInstanceOfSatisfying(WalletCommand.HoldFunds.class, h -> assertThat(h.amount()).isEqualTo(500));
    }

    @Test
    void incomingListingTradesAtTheRestingBidPrice() {
        BuyOrder bid = openBid("bob", 500);
        Listing ask = openListing("alice", 400);

        Trade trade = tradesOfType().getFirst();
        assertThat(trade.getPrice()).isEqualTo(500);
        assertThat(trade.getFee()).isEqualTo(25);
        assertThat(reload(ask).getStatus()).isEqualTo(ListingStatus.MATCHED);
        assertThat(reload(bid).getStatus()).isEqualTo(BuyOrderStatus.MATCHED);
        assertThat(itemCommands(trade.getTradeId())).singleElement()
                .isInstanceOfSatisfying(ItemCommand.TransferItem.class, c -> {
                    assertThat(c.fromPlayer()).isEqualTo("alice");
                    assertThat(c.toPlayer()).isEqualTo("bob");
                });
        assertThat(walletCommands(trade.getTradeId())).singleElement()
                .isInstanceOfSatisfying(WalletCommand.CaptureHold.class, c -> {
                    assertThat(c.price()).isEqualTo(500);
                    assertThat(c.fee()).isEqualTo(25);
                    assertThat(c.holdId()).isEqualTo(bid.getBuyOrderId());
                });
    }

    @Test
    void incomingBidTradesAtTheRestingAskPrice() {
        openListing("alice", 300);
        openBid("bob", 450);

        assertThat(tradesOfType()).singleElement().satisfies(t -> assertThat(t.getPrice()).isEqualTo(300));
    }

    @Test
    void bestPriceFirstThenOldestFirst() {
        Listing first300 = openListing("s1", 300);
        Listing second300 = openListing("s2", 300);
        Listing cheap = openListing("s3", 250);

        openBid("b1", 400);
        openBid("b2", 400);
        openBid("b3", 400);

        assertThat(tradesOfType()).extracting(Trade::getListingId)
                .containsExactly(cheap.getListingId(), first300.getListingId(), second300.getListingId());
    }

    @Test
    void noTradeWhenBidIsBelowAsk() {
        Listing ask = openListing("alice", 500);
        BuyOrder bid = openBid("bob", 499);

        assertThat(tradesOfType()).isEmpty();
        assertThat(reload(ask).getStatus()).isEqualTo(ListingStatus.OPEN);
        assertThat(reload(bid).getStatus()).isEqualTo(BuyOrderStatus.OPEN);
    }

    @Test
    void playerNeverTradesWithThemselves() {
        openListing("alice", 100);
        BuyOrder own = openBid("alice", 200);

        assertThat(tradesOfType()).isEmpty();
        assertThat(reload(own).getStatus()).isEqualTo(BuyOrderStatus.OPEN);
    }

    @Test
    void bothConfirmationsSettleTheTrade() {
        Listing ask = openListing("alice", 300);
        BuyOrder bid = openBid("bob", 300);
        Trade trade = tradesOfType().getFirst();

        saga.onItemReply(new ItemReply.ItemTransferred(UUID.randomUUID(), trade.getTradeId()));
        assertThat(trades.findById(trade.getTradeId()).orElseThrow().getStatus()).isEqualTo(TradeStatus.SETTLING);
        saga.onWalletReply(new WalletReply.HoldCaptured(UUID.randomUUID(), trade.getTradeId()));

        assertThat(trades.findById(trade.getTradeId()).orElseThrow().getStatus()).isEqualTo(TradeStatus.SETTLED);
        assertThat(reload(ask).getStatus()).isEqualTo(ListingStatus.SOLD);
        assertThat(reload(bid).getStatus()).isEqualTo(BuyOrderStatus.FILLED);
    }

    @Test
    void rejectedConfirmationFailsTheTradeForManualReview() {
        openListing("alice", 300);
        openBid("bob", 300);
        Trade trade = tradesOfType().getFirst();

        saga.onWalletReply(new WalletReply.CaptureRejected(UUID.randomUUID(), trade.getTradeId(), "hold is RELEASED"));

        assertThat(trades.findById(trade.getTradeId()).orElseThrow().getStatus()).isEqualTo(TradeStatus.FAILED);
    }

    @Test
    void duplicateEscrowReplyDoesNotMatchTwice() {
        openBid("bob", 500);
        openBid("carol", 500);
        Listing ask = pendingListing("alice", 400);
        var reply = new ItemReply.ItemEscrowed(UUID.randomUUID(), ask.getListingId(), ask.getItemId(), type);

        saga.onItemReply(reply);
        saga.onItemReply(reply);
        saga.onItemReply(new ItemReply.ItemEscrowed(UUID.randomUUID(), ask.getListingId(), ask.getItemId(), type));

        assertThat(tradesOfType()).hasSize(1);
    }

    @Test
    void rejectedEscrowOrHoldNeverReachesTheBook() {
        Listing ask = pendingListing("alice", 400);
        BuyOrder bid = pendingBid("bob", 500);

        saga.onItemReply(new ItemReply.EscrowRejected(UUID.randomUUID(), ask.getListingId(), ask.getItemId(), "not the owner"));
        saga.onWalletReply(new WalletReply.HoldRejected(UUID.randomUUID(), bid.getBuyOrderId(), "not enough coins"));

        assertThat(reload(ask).getStatus()).isEqualTo(ListingStatus.REJECTED);
        assertThat(reload(bid).getStatus()).isEqualTo(BuyOrderStatus.REJECTED);
        assertThat(reload(bid).getReason()).isEqualTo("not enough coins");
    }

    @Test
    void cancellingAnOpenListingReleasesTheItem() {
        Listing ask = openListing("alice", 400);

        trading.cancelListing(ask.getListingId(), ask.getSellerId());

        assertThat(reload(ask).getStatus()).isEqualTo(ListingStatus.CANCELLING);
        assertThat(itemCommands(ask.getListingId())).last().isInstanceOf(ItemCommand.ReleaseEscrow.class);

        saga.onItemReply(new ItemReply.EscrowReleased(UUID.randomUUID(), ask.getListingId(), ask.getItemId()));
        assertThat(reload(ask).getStatus()).isEqualTo(ListingStatus.CANCELLED);
    }

    @Test
    void matchedListingCannotBeCancelled() {
        Listing ask = openListing("alice", 300);
        openBid("bob", 300);

        assertThatThrownBy(() -> trading.cancelListing(ask.getListingId(), ask.getSellerId())).isInstanceOf(ConflictException.class);
    }

    @Test
    void cancelledBuyOrderIsNotMatched() {
        BuyOrder bid = openBid("bob", 500);
        trading.cancelBuyOrder(bid.getBuyOrderId(), bid.getBuyerId());

        openListing("alice", 100);

        assertThat(tradesOfType()).isEmpty();
        assertThat(walletCommands(bid.getBuyOrderId())).last().isInstanceOf(WalletCommand.ReleaseHold.class);
    }

    @Test
    void tenBidsRacingForOneListingProduceOneTrade() throws Exception {
        openListing("alice", 100);
        List<BuyOrder> bids = new ArrayList<>();
        for (int i = 0; i < 10; i++) {
            bids.add(pendingBid("buyer-" + i, 100));
        }
        CountDownLatch gate = new CountDownLatch(1);

        try (ExecutorService pool = Executors.newVirtualThreadPerTaskExecutor()) {
            List<Future<?>> futures = new ArrayList<>();
            for (BuyOrder bid : bids) {
                futures.add(pool.submit(() -> {
                    gate.await();
                    held(bid);
                    return null;
                }));
            }
            gate.countDown();
            for (Future<?> f : futures) {
                f.get();
            }
        }

        assertThat(tradesOfType()).hasSize(1);
        assertThat(bids.stream().map(this::reload).filter(b -> b.getStatus() == BuyOrderStatus.MATCHED)).hasSize(1);
    }

    @Test
    void listingAndBidOpeningAtTheSameMomentAlwaysMatch() throws Exception {
        int pairs = 20;
        List<Listing> asks = new ArrayList<>();
        List<BuyOrder> bids = new ArrayList<>();
        for (int i = 0; i < pairs; i++) {
            asks.add(pendingListing("seller-" + i, 100));
            bids.add(pendingBid("buyer-" + i, 100));
        }

        try (ExecutorService pool = Executors.newVirtualThreadPerTaskExecutor()) {
            for (int i = 0; i < pairs; i++) {
                CountDownLatch gate = new CountDownLatch(1);
                Listing ask = asks.get(i);
                BuyOrder bid = bids.get(i);
                Future<?> a = pool.submit(() -> {
                    gate.await();
                    escrowed(ask);
                    return null;
                });
                Future<?> b = pool.submit(() -> {
                    gate.await();
                    held(bid);
                    return null;
                });
                gate.countDown();
                a.get();
                b.get();
            }
        }

        assertThat(tradesOfType()).hasSize(pairs);
        assertThat(asks.stream().map(this::reload).filter(l -> l.getStatus() == ListingStatus.OPEN)).isEmpty();
    }
}
