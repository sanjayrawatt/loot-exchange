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
@Table(name = "trade_offers")
public class TradeOffer {

    @Id
    @Column(name = "offer_id")
    private UUID offerId;

    @Column(name = "proposer_id", nullable = false, length = 64)
    private String proposerId;

    @Column(name = "recipient_id", nullable = false, length = 64)
    private String recipientId;

    @Column(name = "proposer_coins", nullable = false)
    private long proposerCoins;

    @Column(name = "recipient_coins", nullable = false)
    private long recipientCoins;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 24)
    private OfferStatus status;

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

    @Column(name = "expires_at", nullable = false)
    private Instant expiresAt;

    @Column(name = "deadline_at")
    private Instant deadlineAt;

    @Column(nullable = false)
    private int attempts;

    @Version
    private long version;

    protected TradeOffer() {
    }

    public static TradeOffer propose(String proposerId, String recipientId, long proposerCoins, long recipientCoins,
                                     String idempotencyKey, String requestHash, Instant now, Instant deadline,
                                     Instant expiresAt) {
        TradeOffer o = new TradeOffer();
        o.offerId = UUID.randomUUID();
        o.proposerId = proposerId;
        o.recipientId = recipientId;
        o.proposerCoins = proposerCoins;
        o.recipientCoins = recipientCoins;
        o.status = OfferStatus.ESCROWING_PROPOSER;
        o.idempotencyKey = idempotencyKey;
        o.requestHash = requestHash;
        o.createdAt = now;
        o.updatedAt = now;
        o.deadlineAt = deadline;
        o.expiresAt = expiresAt;
        return o;
    }

    public void offered(Instant now) {
        moveTo(OfferStatus.OFFERED, now, expiresAt);
    }

    public void recipientEscrowing(Instant now, Instant deadline) {
        moveTo(OfferStatus.ESCROWING_RECIPIENT, now, deadline);
    }

    public void swapping(Instant now, Instant deadline) {
        moveTo(OfferStatus.SWAPPING, now, deadline);
    }

    public void completed(Instant now) {
        moveTo(OfferStatus.COMPLETED, now, null);
    }

    public void releasing(String reason, Instant now, Instant retryAt) {
        this.reason = reason;
        moveTo(OfferStatus.RELEASING, now, retryAt);
    }

    public void cancelled(Instant now) {
        moveTo(OfferStatus.CANCELLED, now, null);
    }

    public void failed(String reason, Instant now) {
        this.reason = reason;
        moveTo(OfferStatus.FAILED, now, null);
    }

    public void retryLater(Instant retryAt) {
        attempts++;
        deadlineAt = retryAt;
    }

    public boolean isExpired(Instant now) {
        return !now.isBefore(expiresAt);
    }

    public String playerOn(OfferSide side) {
        return side == OfferSide.PROPOSER ? proposerId : recipientId;
    }

    private void moveTo(OfferStatus next, Instant now, Instant deadline) {
        status = next;
        updatedAt = now;
        deadlineAt = deadline;
    }

    public UUID getOfferId() {
        return offerId;
    }

    public String getProposerId() {
        return proposerId;
    }

    public String getRecipientId() {
        return recipientId;
    }

    public long getProposerCoins() {
        return proposerCoins;
    }

    public long getRecipientCoins() {
        return recipientCoins;
    }

    public OfferStatus getStatus() {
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

    public Instant getExpiresAt() {
        return expiresAt;
    }

    public int getAttempts() {
        return attempts;
    }
}
