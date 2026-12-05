package io.github.sanjayrawatt.checkout.inventory.domain;

import jakarta.persistence.CollectionTable;
import jakarta.persistence.Column;
import jakarta.persistence.ElementCollection;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.FetchType;
import jakarta.persistence.Id;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.Table;

import java.time.Instant;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.UUID;

@Entity
@Table(name = "reservations")
public class Reservation {

    @Id
    @Column(name = "order_id")
    private UUID orderId;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 20)
    private ReservationStatus status;

    @Column(length = 200)
    private String reason;

    @ElementCollection(fetch = FetchType.EAGER)
    @CollectionTable(name = "reservation_lines", joinColumns = @JoinColumn(name = "order_id"))
    private List<ReservationLine> lines = new ArrayList<>();

    @Column(name = "updated_at", nullable = false)
    private Instant updatedAt;

    protected Reservation() {
    }

    private Reservation(UUID orderId, ReservationStatus status, String reason, List<ReservationLine> lines,
                        Instant now) {
        this.orderId = orderId;
        this.status = status;
        this.reason = reason;
        this.lines = new ArrayList<>(lines);
        this.updatedAt = now;
    }

    public static Reservation reserved(UUID orderId, List<ReservationLine> lines, Instant now) {
        return new Reservation(orderId, ReservationStatus.RESERVED, null, lines, now);
    }

    public static Reservation rejected(UUID orderId, String reason, Instant now) {
        return new Reservation(orderId, ReservationStatus.REJECTED, reason, List.of(), now);
    }

    public static Reservation releasedBeforeReserve(UUID orderId, Instant now) {
        return new Reservation(orderId, ReservationStatus.RELEASED, "released before reserve", List.of(), now);
    }

    public void markReleased(Instant now) {
        this.status = ReservationStatus.RELEASED;
        this.updatedAt = now;
    }

    public UUID getOrderId() {
        return orderId;
    }

    public ReservationStatus getStatus() {
        return status;
    }

    public String getReason() {
        return reason;
    }

    public List<ReservationLine> getLines() {
        return Collections.unmodifiableList(lines);
    }
}
