package io.github.sanjayrawatt.loot.item.domain;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

import java.time.Instant;
import java.util.UUID;

@Entity
@Table(name = "escrow_tombstones")
public class EscrowTombstone {

    @Id
    @Column(name = "saga_id")
    private UUID sagaId;

    @Column(nullable = false)
    private Instant at;

    protected EscrowTombstone() {
    }

    public EscrowTombstone(UUID sagaId, Instant at) {
        this.sagaId = sagaId;
        this.at = at;
    }
}
