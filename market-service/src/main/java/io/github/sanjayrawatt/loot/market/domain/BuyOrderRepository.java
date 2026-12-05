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

public interface BuyOrderRepository extends JpaRepository<BuyOrder, UUID> {

    Optional<BuyOrder> findByBuyerIdAndIdempotencyKey(String buyerId, String idempotencyKey);

    List<BuyOrder> findByBuyerIdOrderByCreatedAtDesc(String buyerId, Limit limit);

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select o from BuyOrder o where o.buyOrderId = :id")
    Optional<BuyOrder> lockById(UUID id);

    @Query(value = """
            SELECT * FROM buy_orders
            WHERE item_type = :itemType AND status = 'OPEN' AND max_price >= :price AND buyer_id <> :sellerId
            ORDER BY max_price DESC, created_at, buy_order_id
            LIMIT 1
            FOR UPDATE
            """, nativeQuery = true)
    Optional<BuyOrder> lockBestBid(String itemType, long price, String sellerId);

    @Query(value = """
            SELECT buy_order_id FROM buy_orders
            WHERE status IN ('PENDING_HOLD', 'CANCELLING') AND deadline_at <= :now
            ORDER BY deadline_at
            LIMIT :limit
            FOR UPDATE SKIP LOCKED
            """, nativeQuery = true)
    List<UUID> lockDueIds(Instant now, int limit);

    @Query(value = """
            SELECT max_price, COUNT(*) FROM buy_orders
            WHERE item_type = :itemType AND status = 'OPEN'
            GROUP BY max_price ORDER BY max_price DESC LIMIT :levels
            """, nativeQuery = true)
    List<Object[]> bidLevels(String itemType, int levels);
}
