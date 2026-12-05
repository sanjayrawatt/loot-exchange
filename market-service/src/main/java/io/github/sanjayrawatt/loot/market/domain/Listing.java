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
@Table(name = "listings")
public class Listing {

    @Id
    @Column(name = "listing_id")
    private UUID listingId;

    @Column(name = "seller_id", nullable = false, length = 64)
    private String sellerId;

    @Column(name = "item_id", nullable = false)
    private UUID itemId;

    @Column(name = "item_type", length = 64)
    private String itemType;

    @Column(nullable = false)
    private long price;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 20)
    private ListingStatus status;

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

    protected Listing() {
    }

    public static Listing place(String sellerId, UUID itemId, long price, String idempotencyKey, String requestHash,
                                Instant now, Instant deadline) {
        Listing l = new Listing();
        l.listingId = UUID.randomUUID();
        l.sellerId = sellerId;
        l.itemId = itemId;
        l.price = price;
        l.status = ListingStatus.PENDING_ESCROW;
        l.idempotencyKey = idempotencyKey;
        l.requestHash = requestHash;
        l.createdAt = now;
        l.updatedAt = now;
        l.deadlineAt = deadline;
        return l;
    }

    public boolean open(String itemType, Instant now) {
        if (status != ListingStatus.PENDING_ESCROW) {
            return false;
        }
        this.itemType = itemType;
        moveTo(ListingStatus.OPEN, now, null);
        return true;
    }

    public boolean reject(String reason, Instant now) {
        if (status != ListingStatus.PENDING_ESCROW) {
            return false;
        }
        this.reason = reason;
        moveTo(ListingStatus.REJECTED, now, null);
        return true;
    }

    public void matched(Instant now) {
        if (status != ListingStatus.OPEN) {
            throw new IllegalStateException("listing " + listingId + " is " + status + ", not OPEN");
        }
        moveTo(ListingStatus.MATCHED, now, null);
    }

    public boolean sold(Instant now) {
        if (status != ListingStatus.MATCHED) {
            return false;
        }
        moveTo(ListingStatus.SOLD, now, null);
        return true;
    }

    public boolean canCancel() {
        return status == ListingStatus.PENDING_ESCROW || status == ListingStatus.OPEN;
    }

    public boolean startCancelling(String reason, Instant now, Instant retryAt) {
        if (!canCancel()) {
            return false;
        }
        this.reason = reason;
        moveTo(ListingStatus.CANCELLING, now, retryAt);
        return true;
    }

    public boolean cancelled(Instant now) {
        if (status != ListingStatus.CANCELLING) {
            return false;
        }
        moveTo(ListingStatus.CANCELLED, now, null);
        return true;
    }

    public void retryLater(Instant retryAt) {
        attempts++;
        deadlineAt = retryAt;
    }

    private void moveTo(ListingStatus next, Instant now, Instant deadline) {
        status = next;
        updatedAt = now;
        deadlineAt = deadline;
    }

    public UUID getListingId() {
        return listingId;
    }

    public String getSellerId() {
        return sellerId;
    }

    public UUID getItemId() {
        return itemId;
    }

    public String getItemType() {
        return itemType;
    }

    public long getPrice() {
        return price;
    }

    public ListingStatus getStatus() {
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
