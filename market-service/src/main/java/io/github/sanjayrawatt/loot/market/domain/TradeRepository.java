package io.github.sanjayrawatt.loot.market.domain;

import jakarta.persistence.LockModeType;
import org.springframework.data.domain.Limit;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;

import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

public interface TradeRepository extends JpaRepository<Trade, UUID> {

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select t from Trade t where t.tradeId = :id")
    Optional<Trade> lockById(UUID id);

    @Query(value = """
            SELECT trade_id FROM trades
            WHERE status = 'SETTLING' AND deadline_at <= :now
            ORDER BY deadline_at
            LIMIT :limit
            FOR UPDATE SKIP LOCKED
            """, nativeQuery = true)
    List<UUID> lockDueIds(Instant now, int limit);

    List<Trade> findByItemTypeOrderByCreatedAtDesc(String itemType, Limit limit);

    List<Trade> findByOrderByCreatedAtDesc(Limit limit);
}
