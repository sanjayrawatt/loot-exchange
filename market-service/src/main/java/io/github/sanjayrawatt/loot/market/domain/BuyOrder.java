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
@Table(name = "buy_orders")
public class BuyOrder {

    @Id
    @Column(name = "buy_order_id")
    private UUID buyOrderId;

    @Column(name = "buyer_id", nullable = false, length = 64)
    private String buyerId;

    @Column(name = "item_type", nullable = false, length = 64)
    private String itemType;

    @Column(name = "max_price", nullable = false)
    private long maxPrice;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 20)
    private BuyOrderStatus status;

    @Column(length = 200)
    private String reason;

    @Column(name = "idempotency_key", nullable = false, length = 100, updatable = false)
    private String idempotencyKey;

    @Column(name = "request_hash", nullable = false, length = 64, updatable = false)
    private String requestHash;

    @Column(name = "created_at", nullable = false, updatable = false)
    private Instant createdAt;

    @Column(name = "updated_at", nullable = false)
    private Instant updatedAt;

    @Column(name = "deadline_at")
    private Instant deadlineAt;

    @Column(nullable = false)
    private int attempts;

    @Version
    private long version;

    protected BuyOrder() {
    }

    public static BuyOrder place(String buyerId, String itemType, long maxPrice, String idempotencyKey,
                                 String requestHash, Instant now, Instant deadline) {
        BuyOrder o = new BuyOrder();
        o.buyOrderId = UUID.randomUUID();
        o.buyerId = buyerId;
        o.itemType = itemType;
        o.maxPrice = maxPrice;
        o.status = BuyOrderStatus.PENDING_HOLD;
        o.idempotencyKey = idempotencyKey;
        o.requestHash = requestHash;
        o.createdAt = now;
        o.updatedAt = now;
        o.deadlineAt = deadline;
        return o;
    }

    public boolean open(Instant now) {
        if (status != BuyOrderStatus.PENDING_HOLD) {
            return false;
        }
        moveTo(BuyOrderStatus.OPEN, now, null);
        return true;
    }

    public boolean reject(String reason, Instant now) {
        if (status != BuyOrderStatus.PENDING_HOLD) {
            return false;
        }
        this.reason = reason;
        moveTo(BuyOrderStatus.REJECTED, now, null);
        return true;
    }

    public void matched(Instant now) {
        if (status != BuyOrderStatus.OPEN) {
            throw new IllegalStateException("buy order " + buyOrderId + " is " + status + ", not OPEN");
        }
        moveTo(BuyOrderStatus.MATCHED, now, null);
    }

    public boolean filled(Instant now) {
        if (status != BuyOrderStatus.MATCHED) {
            return false;
        }
        moveTo(BuyOrderStatus.FILLED, now, null);
        return true;
    }

    public boolean canCancel() {
        return status == BuyOrderStatus.PENDING_HOLD || status == BuyOrderStatus.OPEN;
    }

    public boolean startCancelling(String reason, Instant now, Instant retryAt) {
        if (!canCancel()) {
            return false;
        }
        this.reason = reason;
        moveTo(BuyOrderStatus.CANCELLING, now, retryAt);
        return true;
    }

    public boolean cancelled(Instant now) {
        if (status != BuyOrderStatus.CANCELLING) {
            return false;
        }
        moveTo(BuyOrderStatus.CANCELLED, now, null);
        return true;
    }

    public void retryLater(Instant retryAt) {
        attempts++;
        deadlineAt = retryAt;
    }

    private void moveTo(BuyOrderStatus next, Instant now, Instant deadline) {
        status = next;
        updatedAt = now;
        deadlineAt = deadline;
    }

    public UUID getBuyOrderId() {
        return buyOrderId;
    }

    public String getBuyerId() {
        return buyerId;
    }

    public String getItemType() {
        return itemType;
    }

    public long getMaxPrice() {
        return maxPrice;
    }

    public BuyOrderStatus getStatus() {
        return status;
    }

    public String getReason() {
        return reason;
    }

    public String getRequestHash() {
        return requestHash;
    }

    public Instant getCreatedAt() {
        return createdAt;
    }

    public Instant getUpdatedAt() {
        return updatedAt;
    }

    public int getAttempts() {
        return attempts;
    }
}
