package io.github.sanjayrawatt.loot.wallet.domain;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

import java.time.Instant;
import java.util.UUID;

@Entity
@Table(name = "holds")
public class Hold {

    @Id
    @Column(name = "hold_id")
    private UUID holdId;

    @Column(name = "player_id", length = 64)
    private String playerId;

    @Column(nullable = false)
    private long amount;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 20)
    private HoldStatus status;

    @Column(length = 200)
    private String reason;

    @Column(name = "trade_id", unique = true)
    private UUID tradeId;

    @Column(name = "updated_at", nullable = false)
    private Instant updatedAt;

    protected Hold() {
    }

    private Hold(UUID holdId, String playerId, long amount, HoldStatus status, String reason, Instant now) {
        this.holdId = holdId;
        this.playerId = playerId;
        this.amount = amount;
        this.status = status;
        this.reason = reason;
        this.updatedAt = now;
    }

    public static Hold held(UUID holdId, String playerId, long amount, Instant now) {
        return new Hold(holdId, playerId, amount, HoldStatus.HELD, null, now);
    }

    public static Hold rejected(UUID holdId, String playerId, long amount, String reason, Instant now) {
        return new Hold(holdId, playerId, amount, HoldStatus.REJECTED, reason, now);
    }

    public static Hold releasedBeforeHold(UUID holdId, Instant now) {
        return new Hold(holdId, null, 0, HoldStatus.RELEASED, "released before hold", now);
    }

    public void markReleased(Instant now) {
        status = HoldStatus.RELEASED;
        updatedAt = now;
    }

    public void markCaptured(UUID tradeId, Instant now) {
        this.tradeId = tradeId;
        status = HoldStatus.CAPTURED;
        updatedAt = now;
    }

    public UUID getHoldId() {
        return holdId;
    }

    public String getPlayerId() {
        return playerId;
    }

    public long getAmount() {
        return amount;
    }

    public HoldStatus getStatus() {
        return status;
    }

    public String getReason() {
        return reason;
    }

    public UUID getTradeId() {
        return tradeId;
    }
}
