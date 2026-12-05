package io.github.sanjayrawatt.loot.market.live;

import io.github.sanjayrawatt.loot.market.api.Dtos.BookResponse;
import io.github.sanjayrawatt.loot.market.api.Dtos.TradeResponse;
import io.github.sanjayrawatt.loot.market.domain.TradeRepository;
import io.github.sanjayrawatt.loot.market.live.MarketDataService.Ticker;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.context.event.ContextClosedEvent;
import org.springframework.context.event.EventListener;
import org.springframework.data.domain.Limit;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;
import org.springframework.web.servlet.mvc.method.annotation.SseEmitter;

import java.io.IOException;
import java.time.Duration;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CopyOnWriteArraySet;

@Component
public class LiveMarketHub {

    public record Snapshot(String itemType, BookResponse book, Ticker ticker, List<TradeResponse> lastTrades) {}

    private static final Logger log = LoggerFactory.getLogger(LiveMarketHub.class);
    private static final Duration EMITTER_TIMEOUT = Duration.ofMinutes(30);

    private final MarketDataService marketData;
    private final TradeRepository trades;
    private final Map<String, Set<SseEmitter>> subscribers = new ConcurrentHashMap<>();
    private final Set<String> dirty = ConcurrentHashMap.newKeySet();

    public LiveMarketHub(MarketDataService marketData, TradeRepository trades) {
        this.marketData = marketData;
        this.trades = trades;
    }

    public SseEmitter subscribe(String itemType) {
        SseEmitter emitter = new SseEmitter(EMITTER_TIMEOUT.toMillis());
        Set<SseEmitter> set = subscribers.computeIfAbsent(itemType, t -> new CopyOnWriteArraySet<>());
        set.add(emitter);
        Runnable remove = () -> set.remove(emitter);
        emitter.onCompletion(remove);
        emitter.onTimeout(remove);
        emitter.onError(e -> remove.run());
        send(emitter, snapshot(itemType));
        return emitter;
    }

    public void onChange(String itemType) {
        if (subscribers.containsKey(itemType)) {
            dirty.add(itemType);
        }
    }

    public int subscriberCount(String itemType) {
        return subscribers.getOrDefault(itemType, Set.of()).size();
    }

    @Scheduled(fixedDelayString = "${market.live-flush-interval:250ms}")
    void flush() {
        for (String itemType : List.copyOf(dirty)) {
            dirty.remove(itemType);
            Set<SseEmitter> set = subscribers.get(itemType);
            if (set == null || set.isEmpty()) {
                continue;
            }
            Snapshot snapshot = snapshot(itemType);
            set.forEach(emitter -> send(emitter, snapshot));
        }
    }

    @Scheduled(fixedDelay = 15_000)
    void heartbeat() {
        subscribers.values().forEach(set -> set.forEach(emitter -> {
            try {
                emitter.send(SseEmitter.event().comment("keep-alive"));
            } catch (IOException | IllegalStateException e) {
                set.remove(emitter);
            }
        }));
    }

    @EventListener(ContextClosedEvent.class)
    void closeAll() {
        subscribers.values().forEach(set -> set.forEach(SseEmitter::complete));
        subscribers.clear();
    }

    private Snapshot snapshot(String itemType) {
        List<TradeResponse> last = trades.findByItemTypeOrderByCreatedAtDesc(itemType, Limit.of(10)).stream()
                .map(TradeResponse::from).toList();
        return new Snapshot(itemType, marketData.book(itemType), marketData.ticker(itemType), last);
    }

    private void send(SseEmitter emitter, Snapshot snapshot) {
        try {
            emitter.send(SseEmitter.event().name("market").data(snapshot));
        } catch (IOException | IllegalStateException e) {
            log.debug("dropping a closed live subscriber: {}", e.toString());
            emitter.completeWithError(e);
        }
    }
}
