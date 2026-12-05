package io.github.sanjayrawatt.loot.market.saga;

import io.github.sanjayrawatt.loot.contracts.ItemCommand;
import io.github.sanjayrawatt.loot.contracts.ItemReply;
import io.github.sanjayrawatt.loot.contracts.WalletCommand;
import io.github.sanjayrawatt.loot.contracts.WalletReply;
import io.github.sanjayrawatt.loot.market.MarketProperties;
import io.github.sanjayrawatt.loot.market.domain.BuyOrder;
import io.github.sanjayrawatt.loot.market.domain.BuyOrderRepository;
import io.github.sanjayrawatt.loot.market.domain.BuyOrderStatus;
import io.github.sanjayrawatt.loot.market.domain.Listing;
import io.github.sanjayrawatt.loot.market.domain.ListingRepository;
import io.github.sanjayrawatt.loot.market.domain.ListingStatus;
import io.github.sanjayrawatt.loot.market.domain.Trade;
import io.github.sanjayrawatt.loot.market.domain.TradeRepository;
import io.github.sanjayrawatt.loot.market.domain.TradeStatus;
import io.github.sanjayrawatt.loot.market.engine.Matcher;
import io.github.sanjayrawatt.loot.market.live.MarketChangeNotifier;
import io.github.sanjayrawatt.loot.messaging.Inbox;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Clock;
import java.time.Instant;
import java.util.UUID;
import java.util.function.BooleanSupplier;
import java.util.function.Consumer;

@Service
public class MarketSagaService {

    private static final Logger log = LoggerFactory.getLogger(MarketSagaService.class);
    private static final int DEADLINE_BATCH = 100;

    private final Inbox inbox;
    private final ListingRepository listings;
    private final BuyOrderRepository buyOrders;
    private final TradeRepository trades;
    private final Matcher matcher;
    private final MarketRecorder recorder;
    private final OfferSaga offers;
    private final MarketChangeNotifier notifier;
    private final MarketMetrics metrics;
    private final MarketProperties properties;
    private final Clock clock;

    public MarketSagaService(Inbox inbox, ListingRepository listings, BuyOrderRepository buyOrders,
                             TradeRepository trades, Matcher matcher, MarketRecorder recorder, OfferSaga offers,
                             MarketChangeNotifier notifier, MarketMetrics metrics, MarketProperties properties,
                             Clock clock) {
        this.inbox = inbox;
        this.listings = listings;
        this.buyOrders = buyOrders;
        this.trades = trades;
        this.matcher = matcher;
        this.recorder = recorder;
        this.offers = offers;
        this.notifier = notifier;
        this.metrics = metrics;
        this.properties = properties;
        this.clock = clock;
    }

    @Transactional
    public void onItemReply(ItemReply reply) {
        if (!inbox.firstDelivery(reply.messageId())) {
            return;
        }
        Instant now = clock.instant();
        switch (reply) {
            case ItemReply.ItemEscrowed r -> withListing(r.sagaId(), listing -> {
                if (listing.open(r.itemType(), now)) {
                    recorder.event(listing.getListingId(), now, "item in escrow, listing is on the book", listing.getStatus());
                    matcher.matchNewListing(listing, now).ifPresent(trade -> startSettlement(trade, now));
                    notifier.changed(listing.getItemType());
                }
            }, () -> offers.onItemReserved(r.sagaId(), r.itemId(), now));
            case ItemReply.EscrowRejected r -> withListing(r.sagaId(), listing -> {
                if (listing.reject(r.reason(), now)) {
                    recorder.event(listing.getListingId(), now, "escrow rejected: " + r.reason(), listing.getStatus());
                }
            }, () -> offers.onItemRejected(r.sagaId(), r.itemId(), r.reason(), now));
            case ItemReply.EscrowReleased r -> withListing(r.sagaId(), listing -> {
                if (listing.cancelled(now)) {
                    recorder.event(listing.getListingId(), now, "item back with seller", listing.getStatus());
                }
            }, () -> offers.onItemReleased(r.sagaId(), r.itemId(), now));
            case ItemReply.ItemTransferred r -> withTrade(r.sagaId(), trade -> {
                if (trade.onItemTransferred(now)) {
                    recorder.event(trade.getTradeId(), now, "item transferred to buyer", trade.getStatus());
                    finishIfSettled(trade, now);
                }
            }, () -> offers.onLegDone(r.sagaId(), now));
            case ItemReply.TransferRejected r -> withTrade(r.sagaId(), trade -> failTrade(trade, r.reason(), now),
                    () -> offers.onLegFailed(r.sagaId(), r.reason(), now));
        }
    }

    @Transactional
    public void onWalletReply(WalletReply reply) {
        if (!inbox.firstDelivery(reply.messageId())) {
            return;
        }
        Instant now = clock.instant();
        switch (reply) {
            case WalletReply.FundsHeld r -> withBuyOrder(r.sagaId(), order -> {
                if (order.open(now)) {
                    recorder.event(order.getBuyOrderId(), now, "coins on hold, buy order is on the book", order.getStatus());
                    matcher.matchNewBuyOrder(order, now).ifPresent(trade -> startSettlement(trade, now));
                    notifier.changed(order.getItemType());
                }
            }, () -> offers.onCoinsReserved(r.sagaId(), now));
            case WalletReply.HoldRejected r -> withBuyOrder(r.sagaId(), order -> {
                if (order.reject(r.reason(), now)) {
                    recorder.event(order.getBuyOrderId(), now, "hold rejected: " + r.reason(), order.getStatus());
                }
            }, () -> offers.onCoinsRejected(r.sagaId(), r.reason(), now));
            case WalletReply.HoldReleased r -> withBuyOrder(r.sagaId(), order -> {
                if (order.cancelled(now)) {
                    recorder.event(order.getBuyOrderId(), now, "coins back with buyer", order.getStatus());
                }
            }, () -> offers.onCoinsReleased(r.sagaId(), now));
            case WalletReply.HoldCaptured r -> withTrade(r.sagaId(), trade -> {
                if (trade.onFundsCaptured(now)) {
                    recorder.event(trade.getTradeId(), now, "coins paid to seller", trade.getStatus());
                    finishIfSettled(trade, now);
                }
            }, () -> offers.onLegDone(r.sagaId(), now));
            case WalletReply.CaptureRejected r -> withTrade(r.sagaId(), trade -> failTrade(trade, r.reason(), now),
                    () -> offers.onLegFailed(r.sagaId(), r.reason(), now));
        }
    }

    @Transactional
    public int processDeadlines() {
        Instant now = clock.instant();
        int processed = 0;
        for (UUID id : listings.lockDueIds(now, DEADLINE_BATCH)) {
            Listing listing = listings.lockById(id).orElseThrow();
            if (listing.getStatus() == ListingStatus.PENDING_ESCROW) {
                listing.startCancelling("timed out waiting for escrow", now, now.plus(properties.retryDelay(0)));
                recorder.event(id, now, "timed out waiting for escrow, releasing", listing.getStatus());
            } else {
                listing.retryLater(now.plus(properties.retryDelay(listing.getAttempts() + 1)));
                recorder.event(id, now, "release not acknowledged yet, sending again", listing.getStatus());
            }
            recorder.send(new ItemCommand.ReleaseEscrow(UUID.randomUUID(), id, listing.getItemId()));
            processed++;
        }
        for (UUID id : buyOrders.lockDueIds(now, DEADLINE_BATCH)) {
            BuyOrder order = buyOrders.lockById(id).orElseThrow();
            if (order.getStatus() == BuyOrderStatus.PENDING_HOLD) {
                order.startCancelling("timed out waiting for hold", now, now.plus(properties.retryDelay(0)));
                recorder.event(id, now, "timed out waiting for hold, releasing", order.getStatus());
            } else {
                order.retryLater(now.plus(properties.retryDelay(order.getAttempts() + 1)));
                recorder.event(id, now, "release not acknowledged yet, sending again", order.getStatus());
            }
            recorder.send(new WalletCommand.ReleaseHold(UUID.randomUUID(), id));
            processed++;
        }
        for (UUID id : trades.lockDueIds(now, DEADLINE_BATCH)) {
            Trade trade = trades.lockById(id).orElseThrow();
            trade.retryLater(now.plus(properties.retryDelay(trade.getAttempts() + 1)));
            if (!trade.isItemTransferred()) {
                recorder.sendTransfer(trade);
            }
            if (!trade.isFundsCaptured()) {
                recorder.sendCapture(trade);
            }
            recorder.event(id, now, "settlement not acknowledged yet, sending again", trade.getStatus());
            processed++;
        }
        return processed + offers.processDeadlines(now);
    }

    private void startSettlement(Trade trade, Instant now) {
        recorder.event(trade.getTradeId(), now, "matched at " + trade.getPrice() + " (fee " + trade.getFee() + ")",
                trade.getStatus());
        recorder.event(trade.getListingId(), now, "matched in trade " + trade.getTradeId(), ListingStatus.MATCHED);
        recorder.event(trade.getBuyOrderId(), now, "matched in trade " + trade.getTradeId(), BuyOrderStatus.MATCHED);
        recorder.sendTransfer(trade);
        recorder.sendCapture(trade);
        metrics.tradeMatched();
    }

    private void finishIfSettled(Trade trade, Instant now) {
        if (trade.getStatus() != TradeStatus.SETTLED) {
            return;
        }
        listings.lockById(trade.getListingId()).filter(l -> l.sold(now))
                .ifPresent(l -> recorder.event(l.getListingId(), now, "sold for " + trade.getPrice(), l.getStatus()));
        buyOrders.lockById(trade.getBuyOrderId()).filter(o -> o.filled(now))
                .ifPresent(o -> recorder.event(o.getBuyOrderId(), now, "bought for " + trade.getPrice(), o.getStatus()));
        metrics.tradeFinished(trade);
    }

    private void failTrade(Trade trade, String reason, Instant now) {
        if (trade.fail(reason, now)) {
            log.error("trade {} failed and needs manual review: {}", trade.getTradeId(), reason);
            recorder.event(trade.getTradeId(), now, "FAILED, needs manual review: " + reason, trade.getStatus());
            metrics.tradeFinished(trade);
        }
    }

    private void withListing(UUID id, Consumer<Listing> action, BooleanSupplier offerFallback) {
        listings.lockById(id).ifPresentOrElse(action, () -> fallback(id, offerFallback));
    }

    private void withBuyOrder(UUID id, Consumer<BuyOrder> action, BooleanSupplier offerFallback) {
        buyOrders.lockById(id).ifPresentOrElse(action, () -> fallback(id, offerFallback));
    }

    private void withTrade(UUID id, Consumer<Trade> action, BooleanSupplier offerFallback) {
        trades.lockById(id).ifPresentOrElse(action, () -> fallback(id, offerFallback));
    }

    private static void fallback(UUID id, BooleanSupplier offerFallback) {
        if (!offerFallback.getAsBoolean()) {
            log.warn("reply for unknown saga {}", id);
        }
    }
}
