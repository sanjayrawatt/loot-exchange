package io.github.sanjayrawatt.loot.market.live;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.stereotype.Component;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;

@Component
public class MarketChangeNotifier {

    public static final String CHANNEL = "market-changes";

    private static final Logger log = LoggerFactory.getLogger(MarketChangeNotifier.class);

    private final StringRedisTemplate redis;
    private final BookCache cache;

    public MarketChangeNotifier(StringRedisTemplate redis, BookCache cache) {
        this.redis = redis;
        this.cache = cache;
    }

    public void changed(String itemType) {
        if (itemType == null) {
            return;
        }
        Runnable publish = () -> {
            cache.evict(itemType);
            try {
                redis.convertAndSend(CHANNEL, itemType);
            } catch (RuntimeException e) {
                log.warn("could not publish market change for {}: {}", itemType, e.toString());
            }
        };
        if (!TransactionSynchronizationManager.isSynchronizationActive()) {
            publish.run();
            return;
        }
        TransactionSynchronizationManager.registerSynchronization(new TransactionSynchronization() {
            @Override
            public void afterCommit() {
                publish.run();
            }
        });
    }
}
