package io.github.sanjayrawatt.loot.item.domain;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;

import java.time.Instant;
import java.util.UUID;

public interface EscrowTombstoneRepository extends JpaRepository<EscrowTombstone, UUID> {

    @Modifying
    @Query(value = "INSERT INTO escrow_tombstones (saga_id, at) VALUES (:sagaId, :at) ON CONFLICT DO NOTHING",
            nativeQuery = true)
    void insertIfAbsent(UUID sagaId, Instant at);
}
