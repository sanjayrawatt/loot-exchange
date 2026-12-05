package io.github.sanjayrawatt.loot.market.live;

import io.github.sanjayrawatt.loot.market.api.Dtos.BookResponse;
import io.github.sanjayrawatt.loot.market.api.Dtos.Level;
import io.github.sanjayrawatt.loot.market.domain.BuyOrderRepository;
import io.github.sanjayrawatt.loot.market.domain.ListingRepository;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;

import java.time.Instant;
import java.util.List;
import java.util.Map;

@Service
public class MarketDataService {

    public static final int BOOK_LEVELS = 10;

    private static final Map<String, String> INTERVALS = Map.of(
            "1m", "1 minute", "5m", "5 minutes", "15m", "15 minutes", "1h", "1 hour", "1d", "1 day");

    public record Candle(Instant bucket, long open, long high, long low, long close, long trades, long volume) {}

    public record Ticker(String itemType, Long lastPrice, Long high24h, Long low24h, long trades24h, long volume24h,
                         Long bestAsk, Long bestBid) {}

    private final ListingRepository listings;
    private final BuyOrderRepository buyOrders;
    private final JdbcTemplate jdbc;
    private final BookCache cache;

    public MarketDataService(ListingRepository listings, BuyOrderRepository buyOrders, JdbcTemplate jdbc,
                             BookCache cache) {
        this.listings = listings;
        this.buyOrders = buyOrders;
        this.jdbc = jdbc;
        this.cache = cache;
    }

    public static boolean isSupportedInterval(String interval) {
        return INTERVALS.containsKey(interval);
    }

    public BookResponse book(String itemType) {
        return cache.get(itemType).orElseGet(() -> {
            BookResponse fresh = new BookResponse(itemType,
                    toLevels(listings.askLevels(itemType, BOOK_LEVELS)),
                    toLevels(buyOrders.bidLevels(itemType, BOOK_LEVELS)));
            cache.put(fresh);
            return fresh;
        });
    }

    public List<Candle> candles(String itemType, String interval, int limit) {
        String pgInterval = INTERVALS.get(interval);
        return jdbc.query("""
                SELECT date_bin(CAST(? AS interval), created_at, TIMESTAMPTZ '2000-01-01') AS bucket,
                       (array_agg(price ORDER BY created_at, trade_id))[1]           AS open,
                       max(price)                                                    AS high,
                       min(price)                                                    AS low,
                       (array_agg(price ORDER BY created_at DESC, trade_id DESC))[1] AS close,
                       count(*)                                                      AS trades,
                       sum(price)                                                    AS volume
                FROM trades
                WHERE item_type = ? AND status <> 'FAILED'
                  AND created_at >= now() - CAST(? AS interval) * ?
                GROUP BY bucket
                ORDER BY bucket
                """,
                (rs, i) -> new Candle(rs.getTimestamp("bucket").toInstant(), rs.getLong("open"), rs.getLong("high"),
                        rs.getLong("low"), rs.getLong("close"), rs.getLong("trades"), rs.getLong("volume")),
                pgInterval, itemType, pgInterval, limit);
    }

    public Ticker ticker(String itemType) {
        BookResponse book = book(itemType);
        return jdbc.queryForObject("""
                SELECT (SELECT price FROM trades WHERE item_type = ? AND status <> 'FAILED'
                        ORDER BY created_at DESC, trade_id DESC LIMIT 1) AS last_price,
                       max(price) AS high, min(price) AS low, count(*) AS trades, coalesce(sum(price), 0) AS volume
                FROM trades
                WHERE item_type = ? AND status <> 'FAILED' AND created_at >= now() - interval '24 hours'
                """,
                (rs, i) -> new Ticker(itemType, (Long) rs.getObject("last_price", Long.class),
                        (Long) rs.getObject("high", Long.class), (Long) rs.getObject("low", Long.class),
                        rs.getLong("trades"), rs.getLong("volume"),
                        book.asks().isEmpty() ? null : book.asks().getFirst().price(),
                        book.bids().isEmpty() ? null : book.bids().getFirst().price()),
                itemType, itemType);
    }

    private static List<Level> toLevels(List<Object[]> rows) {
        return rows.stream()
                .map(r -> new Level(((Number) r[0]).longValue(), ((Number) r[1]).longValue()))
                .toList();
    }
}
