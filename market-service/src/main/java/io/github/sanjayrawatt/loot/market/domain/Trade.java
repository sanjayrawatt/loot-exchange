package io.github.sanjayrawatt.loot.market.domain;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import jakarta.persistence.Version;

import java.time.Instant;
import java.util.UUID;

@Entity
@Table(name = "trades")
public class Trade {

    @Id
    @Column(name = "trade_id")
    private UUID tradeId;

    @Column(name = "listing_id", nullable = false, unique = true)
    private UUID listingId;

    @Column(name = "buy_order_id", nullable = false, unique = true)
    private UUID buyOrderId;

    @Column(name = "item_id", nullable = false)
    private UUID itemId;

    @Column(name = "item_type", nullable = false, length = 64)
    private String itemType;

    @Column(name = "seller_id", nullable = false, length = 64)
    private String sellerId;

    @Column(name = "buyer_id", nullable = false, length = 64)
    private String buyerId;

    @Column(nullable = false)
    private long price;

    @Column(nullable = false)
    private long fee;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 20)
    private TradeStatus status;

    @Column(name = "item_transferred", nullable = false)
    private boolean itemTransferred;

    @Column(name = "funds_captured", nullable = false)
    private boolean fundsCaptured;

    @Column(length = 200)
    private String reason;

    @Column(name = "created_at", nullable = false, updatable = false)
    private Instant createdAt;

    @Column(name = "settled_at")
    private Instant settledAt;

    @Column(name = "deadline_at")
    private Instant deadlineAt;

    @Column(nullable = false)
    private int attempts;

    @Version
    private long version;

    protected Trade() {
    }

    public static Trade between(Listing listing, BuyOrder buyOrder, long price, long fee, Instant now,
                                Instant deadline) {
        Trade t = new Trade();
        t.tradeId = UUID.randomUUID();
        t.listingId = listing.getListingId();
        t.buyOrderId = buyOrder.getBuyOrderId();
        t.itemId = listing.getItemId();
        t.itemType = listing.getItemType();
        t.sellerId = listing.getSellerId();
        t.buyerId = buyOrder.getBuyerId();
        t.price = price;
        t.fee = fee;
        t.status = TradeStatus.SETTLING;
        t.createdAt = now;
        t.deadlineAt = deadline;
        return t;
    }

    public boolean onItemTransferred(Instant now) {
        if (status != TradeStatus.SETTLING || itemTransferred) {
            return false;
        }
        itemTransferred = true;
        settleIfDone(now);
        return true;
    }

    public boolean onFundsCaptured(Instant now) {
        if (status != TradeStatus.SETTLING || fundsCaptured) {
            return false;
        }
        fundsCaptured = true;
        settleIfDone(now);
        return true;
    }

    public boolean fail(String reason, Instant now) {
        if (status != TradeStatus.SETTLING) {
            return false;
        }
        this.reason = reason;
        status = TradeStatus.FAILED;
        settledAt = now;
        deadlineAt = null;
        return true;
    }

    public void retryLater(Instant retryAt) {
        attempts++;
        deadlineAt = retryAt;
    }

    private void settleIfDone(Instant now) {
        if (itemTransferred && fundsCaptured) {
            status = TradeStatus.SETTLED;
            settledAt = now;
            deadlineAt = null;
        }
    }

    public UUID getTradeId() {
        return tradeId;
    }

    public UUID getListingId() {
        return listingId;
    }

    public UUID getBuyOrderId() {
        return buyOrderId;
    }

    public UUID getItemId() {
        return itemId;
    }

    public String getItemType() {
        return itemType;
    }

    public String getSellerId() {
        return sellerId;
    }

    public String getBuyerId() {
        return buyerId;
    }

    public long getPrice() {
        return price;
    }

    public long getFee() {
        return fee;
    }

    public TradeStatus getStatus() {
        return status;
    }

    public boolean isItemTransferred() {
        return itemTransferred;
    }

    public boolean isFundsCaptured() {
        return fundsCaptured;
    }

    public String getReason() {
        return reason;
    }

    public Instant getCreatedAt() {
        return createdAt;
    }

    public Instant getSettledAt() {
        return settledAt;
    }

    public int getAttempts() {
        return attempts;
    }
}
