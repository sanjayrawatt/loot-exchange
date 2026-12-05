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

public interface ListingRepository extends JpaRepository<Listing, UUID> {

    Optional<Listing> findBySellerIdAndIdempotencyKey(String sellerId, String idempotencyKey);

    List<Listing> findBySellerIdOrderByCreatedAtDesc(String sellerId, Limit limit);

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select l from Listing l where l.listingId = :id")
    Optional<Listing> lockById(UUID id);

    @Query(value = """
            SELECT * FROM listings
            WHERE item_type = :itemType AND status = 'OPEN' AND price <= :maxPrice AND seller_id <> :buyerId
            ORDER BY price, created_at, listing_id
            LIMIT 1
            FOR UPDATE
            """, nativeQuery = true)
    Optional<Listing> lockBestAsk(String itemType, long maxPrice, String buyerId);

    @Query(value = """
            SELECT listing_id FROM listings
            WHERE status IN ('PENDING_ESCROW', 'CANCELLING') AND deadline_at <= :now
            ORDER BY deadline_at
            LIMIT :limit
            FOR UPDATE SKIP LOCKED
            """, nativeQuery = true)
    List<UUID> lockDueIds(Instant now, int limit);

    @Query(value = """
            SELECT price, COUNT(*) FROM listings
            WHERE item_type = :itemType AND status = 'OPEN'
            GROUP BY price ORDER BY price LIMIT :levels
            """, nativeQuery = true)
    List<Object[]> askLevels(String itemType, int levels);
}
