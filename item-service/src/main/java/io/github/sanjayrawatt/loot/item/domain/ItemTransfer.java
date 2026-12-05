package io.github.sanjayrawatt.loot.item.domain;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

import java.time.Instant;
import java.util.UUID;

@Entity
@Table(name = "item_transfers")
public class ItemTransfer {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "item_id", nullable = false)
    private UUID itemId;

    @Column(name = "trade_id", nullable = false, unique = true)
    private UUID tradeId;

    @Column(name = "from_player", nullable = false, length = 64)
    private String fromPlayer;

    @Column(name = "to_player", nullable = false, length = 64)
    private String toPlayer;

    @Column(nullable = false)
    private Instant at;

    protected ItemTransfer() {
    }

    public ItemTransfer(UUID itemId, UUID tradeId, String fromPlayer, String toPlayer, Instant at) {
        this.itemId = itemId;
        this.tradeId = tradeId;
        this.fromPlayer = fromPlayer;
        this.toPlayer = toPlayer;
        this.at = at;
    }

    public UUID getTradeId() {
        return tradeId;
    }

    public String getFromPlayer() {
        return fromPlayer;
    }

    public String getToPlayer() {
        return toPlayer;
    }

    public Instant getAt() {
        return at;
    }
}
