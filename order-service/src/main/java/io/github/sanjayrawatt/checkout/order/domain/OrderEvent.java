package io.github.sanjayrawatt.checkout.order.domain;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

import java.time.Instant;
import java.util.UUID;

@Entity
@Table(name = "order_events")
public class OrderEvent {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "order_id", nullable = false)
    private UUID orderId;

    @Column(name = "at", nullable = false)
    private Instant at;

    @Column(nullable = false, length = 300)
    private String description;

    @Column(name = "status_after", nullable = false, length = 20)
    private String statusAfter;

    protected OrderEvent() {
    }

    public OrderEvent(UUID orderId, Instant at, String description, OrderStatus statusAfter) {
        this.orderId = orderId;
        this.at = at;
        this.description = description;
        this.statusAfter = statusAfter.name();
    }

    public Instant getAt() {
        return at;
    }

    public String getDescription() {
        return description;
    }

    public String getStatusAfter() {
        return statusAfter;
    }
}
