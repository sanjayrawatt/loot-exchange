package io.github.sanjayrawatt.loot.market.domain;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

import java.util.UUID;

@Entity
@Table(name = "offer_reservations")
public class OfferReservation {

    @Id
    @Column(name = "reservation_id")
    private UUID reservationId;

    @Column(name = "offer_id", nullable = false)
    private UUID offerId;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 12)
    private OfferSide side;

    @Column(name = "item_id")
    private UUID itemId;

    @Column(nullable = false)
    private long coins;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 12)
    private ReservationStatus status;

    @Column(length = 200)
    private String reason;

    @Column(nullable = false)
    private boolean released;

    protected OfferReservation() {
    }

    private OfferReservation(UUID offerId, OfferSide side, UUID itemId, long coins) {
        this.reservationId = UUID.randomUUID();
        this.offerId = offerId;
        this.side = side;
        this.itemId = itemId;
        this.coins = coins;
        this.status = ReservationStatus.WAITING;
    }

    public static OfferReservation item(UUID offerId, OfferSide side, UUID itemId) {
        return new OfferReservation(offerId, side, itemId, 0);
    }

    public static OfferReservation coins(UUID offerId, OfferSide side, long coins) {
        return new OfferReservation(offerId, side, null, coins);
    }

    public boolean isItem() {
        return itemId != null;
    }

    public void requested() {
        status = ReservationStatus.PENDING;
    }

    public boolean reserved() {
        if (status != ReservationStatus.PENDING) {
            return false;
        }
        status = ReservationStatus.RESERVED;
        return true;
    }

    public void rejected(String reason) {
        if (status == ReservationStatus.PENDING) {
            status = ReservationStatus.REJECTED;
            this.reason = reason;
        }
    }

    public boolean needsRelease() {
        return (status == ReservationStatus.PENDING || status == ReservationStatus.RESERVED) && !released;
    }

    public boolean isSettledForCancel() {
        return !needsRelease();
    }

    public void markReleased() {
        released = true;
    }

    public UUID getReservationId() {
        return reservationId;
    }

    public UUID getOfferId() {
        return offerId;
    }

    public OfferSide getSide() {
        return side;
    }

    public UUID getItemId() {
        return itemId;
    }

    public long getCoins() {
        return coins;
    }

    public ReservationStatus getStatus() {
        return status;
    }

    public String getReason() {
        return reason;
    }

    public boolean isReleased() {
        return released;
    }
}
