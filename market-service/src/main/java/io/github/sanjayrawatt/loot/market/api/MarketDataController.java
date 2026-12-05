package io.github.sanjayrawatt.loot.market.api;

import io.github.sanjayrawatt.loot.market.api.Dtos.BookResponse;
import io.github.sanjayrawatt.loot.market.api.Dtos.EventResponse;
import io.github.sanjayrawatt.loot.market.api.Dtos.TradeResponse;
import io.github.sanjayrawatt.loot.market.domain.MarketEventRepository;
import io.github.sanjayrawatt.loot.market.domain.TradeRepository;
import io.github.sanjayrawatt.loot.market.live.LiveMarketHub;
import io.github.sanjayrawatt.loot.market.live.MarketDataService;
import io.github.sanjayrawatt.loot.market.live.MarketDataService.Candle;
import io.github.sanjayrawatt.loot.market.live.MarketDataService.Ticker;
import io.github.sanjayrawatt.loot.market.service.NotFoundException;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import org.springframework.data.domain.Limit;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.server.ResponseStatusException;
import org.springframework.web.servlet.mvc.method.annotation.SseEmitter;

import java.util.List;
import java.util.UUID;

@RestController
public class MarketDataController {

    private final MarketDataService marketData;
    private final LiveMarketHub hub;
    private final TradeRepository trades;
    private final MarketEventRepository events;

    public MarketDataController(MarketDataService marketData, LiveMarketHub hub, TradeRepository trades,
                                MarketEventRepository events) {
        this.marketData = marketData;
        this.hub = hub;
        this.trades = trades;
        this.events = events;
    }

    @GetMapping("/market/{itemType}/book")
    public BookResponse book(@PathVariable String itemType) {
        return marketData.book(itemType);
    }

    @GetMapping("/market/{itemType}/ticker")
    public Ticker ticker(@PathVariable String itemType) {
        return marketData.ticker(itemType);
    }

    @GetMapping("/market/{itemType}/candles")
    public List<Candle> candles(@PathVariable String itemType,
                                @RequestParam(defaultValue = "1m") String interval,
                                @RequestParam(defaultValue = "60") @Min(1) @Max(500) int limit) {
        if (!MarketDataService.isSupportedInterval(interval)) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "interval must be one of 1m, 5m, 15m, 1h, 1d");
        }
        return marketData.candles(itemType, interval, limit);
    }

    @GetMapping(path = "/market/{itemType}/stream", produces = MediaType.TEXT_EVENT_STREAM_VALUE)
    public SseEmitter stream(@PathVariable String itemType) {
        return hub.subscribe(itemType);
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
}
