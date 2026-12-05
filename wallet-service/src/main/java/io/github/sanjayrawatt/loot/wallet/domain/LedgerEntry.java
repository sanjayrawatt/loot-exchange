package io.github.sanjayrawatt.loot.wallet.domain;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

import java.time.Instant;
import java.util.UUID;

@Entity
@Table(name = "ledger_entries")
public class LedgerEntry {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "ref_id", nullable = false)
    private UUID refId;

    @Column(name = "player_id", nullable = false, length = 64)
    private String playerId;

    @Column(name = "available_delta", nullable = false)
    private long availableDelta;

    @Column(name = "held_delta", nullable = false)
    private long heldDelta;

    @Column(nullable = false, length = 40)
    private String reason;

    @Column(nullable = false)
    private Instant at;

    protected LedgerEntry() {
    }

    public LedgerEntry(UUID refId, String playerId, long availableDelta, long heldDelta, String reason, Instant at) {
        this.refId = refId;
        this.playerId = playerId;
        this.availableDelta = availableDelta;
        this.heldDelta = heldDelta;
        this.reason = reason;
        this.at = at;
    }

    public UUID getRefId() {
        return refId;
    }

    public String getPlayerId() {
        return playerId;
    }

    public long getAvailableDelta() {
        return availableDelta;
    }

    public long getHeldDelta() {
        return heldDelta;
    }

    public String getReason() {
        return reason;
    }

    public Instant getAt() {
        return at;
    }
}
