package io.github.sanjayrawatt.loot.market.domain;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

import java.time.Instant;
import java.util.UUID;

@Entity
@Table(name = "market_events")
public class MarketEvent {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "subject_id", nullable = false)
    private UUID subjectId;

    @Column(nullable = false)
    private Instant at;

    @Column(nullable = false, length = 300)
    private String description;

    @Column(name = "status_after", nullable = false, length = 20)
    private String statusAfter;

    protected MarketEvent() {
    }

    public MarketEvent(UUID subjectId, Instant at, String description, Enum<?> statusAfter) {
        this.subjectId = subjectId;
        this.at = at;
        this.description = description.length() > 300 ? description.substring(0, 300) : description;
        this.statusAfter = statusAfter.name();
    }

    public UUID getSubjectId() {
        return subjectId;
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
