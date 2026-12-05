package io.github.sanjayrawatt.loot.market.engine;

import io.github.sanjayrawatt.loot.market.MarketProperties;
import io.github.sanjayrawatt.loot.market.domain.BuyOrder;
import io.github.sanjayrawatt.loot.market.domain.BuyOrderRepository;
import io.github.sanjayrawatt.loot.market.domain.Listing;
import io.github.sanjayrawatt.loot.market.domain.ListingRepository;
import io.github.sanjayrawatt.loot.market.domain.Trade;
import io.github.sanjayrawatt.loot.market.domain.TradeRepository;
import jakarta.persistence.EntityManager;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;
import java.util.Optional;

@Component
public class Matcher {

    private final ListingRepository listings;
    private final BuyOrderRepository buyOrders;
    private final TradeRepository trades;
    private final EntityManager entityManager;
    private final JdbcTemplate jdbc;
    private final MarketProperties properties;

    public Matcher(ListingRepository listings, BuyOrderRepository buyOrders, TradeRepository trades,
                   EntityManager entityManager, JdbcTemplate jdbc, MarketProperties properties) {
        this.listings = listings;
        this.buyOrders = buyOrders;
        this.trades = trades;
        this.entityManager = entityManager;
        this.jdbc = jdbc;
        this.properties = properties;
    }

    @Transactional(propagation = Propagation.MANDATORY)
    public Optional<Trade> matchNewListing(Listing listing, Instant now) {
        lockBook(listing.getItemType());
        return buyOrders.lockBestBid(listing.getItemType(), listing.getPrice(), listing.getSellerId())
                .map(bid -> trade(listing, bid, bid.getMaxPrice(), now));
    }

    @Transactional(propagation = Propagation.MANDATORY)
    public Optional<Trade> matchNewBuyOrder(BuyOrder buyOrder, Instant now) {
        lockBook(buyOrder.getItemType());
        return listings.lockBestAsk(buyOrder.getItemType(), buyOrder.getMaxPrice(), buyOrder.getBuyerId())
                .map(ask -> trade(ask, buyOrder, ask.getPrice(), now));
    }

    private void lockBook(String itemType) {
        entityManager.flush();
        jdbc.query("SELECT pg_advisory_xact_lock(hashtext(?))", rs -> null, itemType);
    }

    private Trade trade(Listing listing, BuyOrder buyOrder, long makerPrice, Instant now) {
        listing.matched(now);
        buyOrder.matched(now);
        long fee = Fees.feeFor(makerPrice, properties.feeBps());
        return trades.save(Trade.between(listing, buyOrder, makerPrice, fee, now, now.plus(properties.stepTimeout())));
    }
}
