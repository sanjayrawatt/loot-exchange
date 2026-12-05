package io.github.sanjayrawatt.loot.wallet.domain;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

@Entity
@Table(name = "wallets")
public class Wallet {

    public static final String MARKET_FEES = "market-fees";

    @Id
    @Column(name = "player_id", length = 64)
    private String playerId;

    @Column(nullable = false)
    private long available;

    @Column(nullable = false)
    private long held;

    protected Wallet() {
    }

    public Wallet(String playerId, long available) {
        if (available < 0) {
            throw new IllegalArgumentException("available must be >= 0");
        }
        this.playerId = playerId;
        this.available = available;
    }

    public boolean canHold(long amount) {
        return amount >= 0 && available >= amount;
    }

    public void hold(long amount) {
        if (!canHold(amount)) {
            throw new IllegalStateException("cannot hold " + amount + " for " + playerId);
        }
        available -= amount;
        held += amount;
    }

    public void release(long amount) {
        if (held < amount) {
            throw new IllegalStateException("cannot release more than held for " + playerId);
        }
        held -= amount;
        available += amount;
    }

    public void spendHeld(long heldAmount, long spent) {
        if (held < heldAmount || spent > heldAmount || spent < 0) {
            throw new IllegalStateException("bad capture of " + spent + " from hold " + heldAmount);
        }
        held -= heldAmount;
        available += heldAmount - spent;
    }

    public void credit(long amount) {
        if (amount < 0) {
            throw new IllegalArgumentException("credit must be >= 0");
        }
        available = Math.addExact(available, amount);
    }

    public void setAvailable(long available) {
        if (available < 0) {
            throw new IllegalArgumentException("available must be >= 0");
        }
        this.available = available;
    }

    public String getPlayerId() {
        return playerId;
    }

    public long getAvailable() {
        return available;
    }

    public long getHeld() {
        return held;
    }
}
