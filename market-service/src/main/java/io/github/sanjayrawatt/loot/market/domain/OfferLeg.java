package io.github.sanjayrawatt.loot.market.domain;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

import java.util.UUID;

@Entity
@Table(name = "offer_legs")
public class OfferLeg {

    @Id
    @Column(name = "leg_id")
    private UUID legId;

    @Column(name = "offer_id", nullable = false)
    private UUID offerId;

    @Column(name = "item_id")
    private UUID itemId;

    @Column(name = "hold_id")
    private UUID holdId;

    @Column(nullable = false)
    private long coins;

    @Column(name = "from_player", nullable = false, length = 64)
    private String fromPlayer;

    @Column(name = "to_player", nullable = false, length = 64)
    private String toPlayer;

    @Column(nullable = false)
    private boolean done;

    protected OfferLeg() {
    }

    private OfferLeg(UUID offerId, UUID itemId, UUID holdId, long coins, String fromPlayer, String toPlayer) {
        this.legId = UUID.randomUUID();
        this.offerId = offerId;
        this.itemId = itemId;
        this.holdId = holdId;
        this.coins = coins;
        this.fromPlayer = fromPlayer;
        this.toPlayer = toPlayer;
    }

    public static OfferLeg item(UUID offerId, UUID itemId, String from, String to) {
        return new OfferLeg(offerId, itemId, null, 0, from, to);
    }

    public static OfferLeg coins(UUID offerId, UUID holdId, long coins, String from, String to) {
        return new OfferLeg(offerId, null, holdId, coins, from, to);
    }

    public boolean isItem() {
        return itemId != null;
    }

    public boolean markDone() {
        if (done) {
            return false;
        }
        done = true;
        return true;
    }

    public UUID getLegId() {
        return legId;
    }

    public UUID getOfferId() {
        return offerId;
    }

    public UUID getItemId() {
        return itemId;
    }

    public UUID getHoldId() {
        return holdId;
    }

    public long getCoins() {
        return coins;
    }

    public String getFromPlayer() {
        return fromPlayer;
    }

    public String getToPlayer() {
        return toPlayer;
    }

    public boolean isDone() {
        return done;
    }
}
