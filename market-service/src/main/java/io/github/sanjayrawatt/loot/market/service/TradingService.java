package io.github.sanjayrawatt.loot.market.service;

import io.github.sanjayrawatt.loot.contracts.ItemCommand;
import io.github.sanjayrawatt.loot.contracts.WalletCommand;
import io.github.sanjayrawatt.loot.market.MarketProperties;
import io.github.sanjayrawatt.loot.market.domain.BuyOrder;
import io.github.sanjayrawatt.loot.market.domain.BuyOrderRepository;
import io.github.sanjayrawatt.loot.market.domain.Listing;
import io.github.sanjayrawatt.loot.market.domain.ListingRepository;
import io.github.sanjayrawatt.loot.market.idempotency.IdempotencyKeyReusedException;
import io.github.sanjayrawatt.loot.market.live.MarketChangeNotifier;
import io.github.sanjayrawatt.loot.market.idempotency.RequestHasher;
import io.github.sanjayrawatt.loot.market.saga.MarketRecorder;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionTemplate;

import java.time.Clock;
import java.time.Instant;
import java.util.Optional;
import java.util.UUID;
import java.util.function.Function;
import java.util.function.Supplier;

@Service
public class TradingService {

    private final ListingRepository listings;
    private final BuyOrderRepository buyOrders;
    private final MarketRecorder recorder;
    private final MarketChangeNotifier notifier;
    private final MarketProperties properties;
    private final TransactionTemplate tx;
    private final Clock clock;

    public TradingService(ListingRepository listings, BuyOrderRepository buyOrders, MarketRecorder recorder,
                          MarketChangeNotifier notifier, MarketProperties properties, TransactionTemplate tx,
                          Clock clock) {
        this.listings = listings;
        this.buyOrders = buyOrders;
        this.recorder = recorder;
        this.notifier = notifier;
        this.properties = properties;
        this.tx = tx;
        this.clock = clock;
    }

    public Placed<Listing> placeListing(String key, String sellerId, UUID itemId, long price) {
        String hash = RequestHasher.hash("listing", sellerId, itemId, price);
        return placeOnce(key, hash,
                () -> listings.findBySellerIdAndIdempotencyKey(sellerId, key),
                Listing::getRequestHash,
                () -> {
                    Instant now = clock.instant();
                    Listing listing = listings.saveAndFlush(
                            Listing.place(sellerId, itemId, price, key, hash, now, now.plus(properties.stepTimeout())));
                    recorder.event(listing.getListingId(), now, "listed at " + price + ", escrowing item",
                            listing.getStatus());
                    recorder.send(new ItemCommand.EscrowItem(UUID.randomUUID(), listing.getListingId(), itemId, sellerId));
                    return listing;
                });
    }

    public Placed<BuyOrder> placeBuyOrder(String key, String buyerId, String itemType, long maxPrice) {
        String hash = RequestHasher.hash("buy", buyerId, itemType, maxPrice);
        return placeOnce(key, hash,
                () -> buyOrders.findByBuyerIdAndIdempotencyKey(buyerId, key),
                BuyOrder::getRequestHash,
                () -> {
                    Instant now = clock.instant();
                    BuyOrder order = buyOrders.saveAndFlush(
                            BuyOrder.place(buyerId, itemType, maxPrice, key, hash, now, now.plus(properties.stepTimeout())));
                    recorder.event(order.getBuyOrderId(), now, "bid " + maxPrice + " for " + itemType + ", holding coins",
                            order.getStatus());
                    recorder.send(new WalletCommand.HoldFunds(UUID.randomUUID(), order.getBuyOrderId(), buyerId, maxPrice));
                    return order;
                });
    }

    @Transactional
    public Listing cancelListing(UUID listingId, String playerId) {
        Listing listing = listings.lockById(listingId).orElseThrow(() -> new NotFoundException("listing " + listingId));
        if (!listing.getSellerId().equals(playerId)) {
            throw new ForbiddenException("only the seller can cancel this listing");
        }
        Instant now = clock.instant();
        if (!listing.startCancelling("cancelled by seller", now, now.plus(properties.retryDelay(0)))) {
            throw new ConflictException("listing is " + listing.getStatus() + " and cannot be cancelled");
        }
        recorder.event(listingId, now, "cancelled by seller, releasing item", listing.getStatus());
        recorder.send(new ItemCommand.ReleaseEscrow(UUID.randomUUID(), listingId, listing.getItemId()));
        notifier.changed(listing.getItemType());
        return listing;
    }

    @Transactional
    public BuyOrder cancelBuyOrder(UUID buyOrderId, String playerId) {
        BuyOrder order = buyOrders.lockById(buyOrderId).orElseThrow(() -> new NotFoundException("buy order " + buyOrderId));
        if (!order.getBuyerId().equals(playerId)) {
            throw new ForbiddenException("only the buyer can cancel this buy order");
        }
        Instant now = clock.instant();
        if (!order.startCancelling("cancelled by buyer", now, now.plus(properties.retryDelay(0)))) {
            throw new ConflictException("buy order is " + order.getStatus() + " and cannot be cancelled");
        }
        recorder.event(buyOrderId, now, "cancelled by buyer, releasing coins", order.getStatus());
        recorder.send(new WalletCommand.ReleaseHold(UUID.randomUUID(), buyOrderId));
        notifier.changed(order.getItemType());
        return order;
    }

    private <T> Placed<T> placeOnce(String key, String hash, Supplier<Optional<T>> existing,
                                    Function<T, String> hashOf, Supplier<T> create) {
        Optional<T> found = existing.get();
        if (found.isPresent()) {
            return replay(found.get(), key, hash, hashOf);
        }
        try {
            return new Placed<>(tx.execute(status -> create.get()), true);
        } catch (DataIntegrityViolationException raceLost) {
            T winner = existing.get().orElseThrow(() -> raceLost);
            return replay(winner, key, hash, hashOf);
        }
    }

    private static <T> Placed<T> replay(T existing, String key, String hash, Function<T, String> hashOf) {
        if (!hashOf.apply(existing).equals(hash)) {
            throw new IdempotencyKeyReusedException(key);
        }
        return new Placed<>(existing, false);
    }
}
