package io.github.sanjayrawatt.loot.market.live;

import io.github.sanjayrawatt.loot.contracts.ItemReply;
import io.github.sanjayrawatt.loot.contracts.WalletReply;
import io.github.sanjayrawatt.loot.market.TestcontainersConfiguration;
import io.github.sanjayrawatt.loot.market.domain.BuyOrder;
import io.github.sanjayrawatt.loot.market.domain.Listing;
import io.github.sanjayrawatt.loot.market.live.MarketDataService.Candle;
import io.github.sanjayrawatt.loot.market.saga.MarketSagaService;
import io.github.sanjayrawatt.loot.market.service.TradingService;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.data.redis.core.StringRedisTemplate;

import java.time.Duration;
import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.awaitility.Awaitility.await;

@Import(TestcontainersConfiguration.class)
@SpringBootTest(properties = "market.deadline-scan-interval=1h")
class MarketDataTest {

    @Autowired
    private TradingService trading;

    @Autowired
    private MarketSagaService saga;

    @Autowired
    private MarketDataService marketData;

    @Autowired
    private StringRedisTemplate redis;

    private final String type = "type-" + UUID.randomUUID();

    private void openListing(String seller, long price) {
        Listing l = trading.placeListing(UUID.randomUUID().toString(), seller, UUID.randomUUID(), price).value();
        saga.onItemReply(new ItemReply.ItemEscrowed(UUID.randomUUID(), l.getListingId(), l.getItemId(), type));
    }

    private void openBid(String buyer, long price) {
        BuyOrder o = trading.placeBuyOrder(UUID.randomUUID().toString(), buyer, type, price).value();
        saga.onWalletReply(new WalletReply.FundsHeld(UUID.randomUUID(), o.getBuyOrderId()));
    }

    private void tradeAt(long price) {
        openListing("seller", price);
        openBid("buyer", price);
    }

    @Test
    void candleHasOpenHighLowCloseAndVolume() {
        tradeAt(300);
        tradeAt(500);
        tradeAt(400);

        List<Candle> candles = marketData.candles(type, "1m", 5);

        assertThat(candles).last().satisfies(c -> {
            assertThat(c.open()).isEqualTo(300);
            assertThat(c.high()).isEqualTo(500);
            assertThat(c.low()).isEqualTo(300);
            assertThat(c.close()).isEqualTo(400);
            assertThat(c.trades()).isEqualTo(3);
            assertThat(c.volume()).isEqualTo(1_200);
        });
    }

    @Test
    void tickerShowsLastPriceRangeAndTopOfBook() {
        tradeAt(300);
        tradeAt(500);
        openListing("seller", 900);
        openBid("buyer", 100);

        var ticker = marketData.ticker(type);

        assertThat(ticker.lastPrice()).isEqualTo(500);
        assertThat(ticker.high24h()).isEqualTo(500);
        assertThat(ticker.low24h()).isEqualTo(300);
        assertThat(ticker.trades24h()).isEqualTo(2);
        assertThat(ticker.bestAsk()).isEqualTo(900);
        assertThat(ticker.bestBid()).isEqualTo(100);
    }

    @Test
    void emptyMarketHasNoPrices() {
        var ticker = marketData.ticker(type);

        assertThat(ticker.lastPrice()).isNull();
        assertThat(ticker.bestAsk()).isNull();
        assertThat(marketData.candles(type, "1h", 24)).isEmpty();
    }

    @Test
    void bookIsCachedInRedisAndEvictedWhenTheBookChanges() {
        openListing("seller", 700);
        assertThat(marketData.book(type).asks()).singleElement().satisfies(l -> assertThat(l.price()).isEqualTo(700));
        assertThat(redis.hasKey(BookCache.key(type))).isTrue();

        openListing("seller", 650);

        await().atMost(Duration.ofSeconds(5)).until(() -> !redis.hasKey(BookCache.key(type)));
        assertThat(marketData.book(type).asks()).extracting(l -> l.price()).containsExactly(650L, 700L);
    }
}
