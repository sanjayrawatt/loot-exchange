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

public interface TradeOfferRepository extends JpaRepository<TradeOffer, UUID> {

    Optional<TradeOffer> findByProposerIdAndIdempotencyKey(String proposerId, String idempotencyKey);

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select o from TradeOffer o where o.offerId = :id")
    Optional<TradeOffer> lockById(UUID id);

    @Query(value = """
            SELECT offer_id FROM trade_offers
            WHERE status IN ('ESCROWING_PROPOSER', 'OFFERED', 'ESCROWING_RECIPIENT', 'SWAPPING', 'RELEASING')
              AND deadline_at <= :now
            ORDER BY deadline_at
            LIMIT :limit
            FOR UPDATE SKIP LOCKED
            """, nativeQuery = true)
    List<UUID> lockDueIds(Instant now, int limit);

    @Query("select o from TradeOffer o where o.proposerId = :playerId or o.recipientId = :playerId order by o.createdAt desc")
    List<TradeOffer> findForPlayer(String playerId, Limit limit);
}
