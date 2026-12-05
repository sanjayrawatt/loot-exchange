package io.github.sanjayrawatt.loot.market.live;

import io.github.sanjayrawatt.loot.market.api.Dtos.BookResponse;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.stereotype.Component;
import tools.jackson.databind.json.JsonMapper;

import java.time.Duration;
import java.util.Optional;

@Component
public class BookCache {

    private static final Logger log = LoggerFactory.getLogger(BookCache.class);

    private final StringRedisTemplate redis;
    private final JsonMapper json;
    private final Duration ttl;

    public BookCache(StringRedisTemplate redis, JsonMapper json, @Value("${market.book-cache-ttl:5s}") Duration ttl) {
        this.redis = redis;
        this.json = json;
        this.ttl = ttl;
    }

    public static String key(String itemType) {
        return "book:" + itemType;
    }

    public Optional<BookResponse> get(String itemType) {
        try {
            String cached = redis.opsForValue().get(key(itemType));
            return Optional.ofNullable(cached).map(s -> json.readValue(s, BookResponse.class));
        } catch (RuntimeException e) {
            log.warn("book cache read failed for {}, falling back to the database: {}", itemType, e.toString());
            return Optional.empty();
        }
    }

    public void put(BookResponse book) {
        try {
            redis.opsForValue().set(key(book.itemType()), json.writeValueAsString(book), ttl);
        } catch (RuntimeException e) {
            log.warn("book cache write failed for {}: {}", book.itemType(), e.toString());
        }
    }

    public void evict(String itemType) {
        try {
            redis.delete(key(itemType));
        } catch (RuntimeException e) {
            log.warn("book cache evict failed for {}: {}", itemType, e.toString());
        }
    }
}
