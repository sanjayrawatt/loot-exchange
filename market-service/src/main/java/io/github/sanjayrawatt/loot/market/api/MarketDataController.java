package io.github.sanjayrawatt.loot.market.api;

import io.github.sanjayrawatt.loot.market.api.Dtos.BookResponse;
import io.github.sanjayrawatt.loot.market.api.Dtos.EventResponse;
import io.github.sanjayrawatt.loot.market.api.Dtos.Level;
import io.github.sanjayrawatt.loot.market.api.Dtos.TradeResponse;
import io.github.sanjayrawatt.loot.market.domain.BuyOrderRepository;
import io.github.sanjayrawatt.loot.market.domain.ListingRepository;
import io.github.sanjayrawatt.loot.market.domain.MarketEventRepository;
import io.github.sanjayrawatt.loot.market.domain.TradeRepository;
import io.github.sanjayrawatt.loot.market.service.NotFoundException;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import org.springframework.data.domain.Limit;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;
import java.util.UUID;

@RestController
public class MarketDataController {

    private final ListingRepository listings;
    private final BuyOrderRepository buyOrders;
    private final TradeRepository trades;
    private final MarketEventRepository events;

    public MarketDataController(ListingRepository listings, BuyOrderRepository buyOrders, TradeRepository trades,
                                MarketEventRepository events) {
        this.listings = listings;
        this.buyOrders = buyOrders;
        this.trades = trades;
        this.events = events;
    }

    @GetMapping("/market/{itemType}/book")
    public BookResponse book(@PathVariable String itemType,
                             @RequestParam(defaultValue = "10") @Min(1) @Max(50) int levels) {
        return new BookResponse(itemType, toLevels(listings.askLevels(itemType, levels)),
                toLevels(buyOrders.bidLevels(itemType, levels)));
    }

    @GetMapping("/market/{itemType}/trades")
    public List<TradeResponse> tradesFor(@PathVariable String itemType,
                                         @RequestParam(defaultValue = "50") @Min(1) @Max(500) int limit) {
        return trades.findByItemTypeOrderByCreatedAtDesc(itemType, Limit.of(limit)).stream()
                .map(TradeResponse::from).toList();
    }

    @GetMapping("/trades")
    public List<TradeResponse> recentTrades(@RequestParam(defaultValue = "25") @Min(1) @Max(100) int limit) {
        return trades.findByOrderByCreatedAtDesc(Limit.of(limit)).stream().map(TradeResponse::from).toList();
    }

    @GetMapping("/trades/{id}")
    public TradeResponse trade(@PathVariable UUID id) {
        return trades.findById(id).map(TradeResponse::from).orElseThrow(() -> new NotFoundException("trade " + id));
    }

    @GetMapping("/events/{subjectId}")
    public List<EventResponse> events(@PathVariable UUID subjectId) {
        return events.findBySubjectIdOrderByIdAsc(subjectId).stream().map(EventResponse::from).toList();
    }

    private static List<Level> toLevels(List<Object[]> rows) {
        return rows.stream()
                .map(r -> new Level(((Number) r[0]).longValue(), ((Number) r[1]).longValue()))
                .toList();
    }
}
