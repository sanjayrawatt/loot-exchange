package io.github.sanjayrawatt.loot.market.live;

import io.github.sanjayrawatt.loot.contracts.ItemReply;
import io.github.sanjayrawatt.loot.contracts.WalletReply;
import io.github.sanjayrawatt.loot.market.TestcontainersConfiguration;
import io.github.sanjayrawatt.loot.market.domain.BuyOrder;
import io.github.sanjayrawatt.loot.market.domain.Listing;
import io.github.sanjayrawatt.loot.market.saga.MarketSagaService;
import io.github.sanjayrawatt.loot.market.service.TradingService;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;

import java.io.BufferedReader;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.CopyOnWriteArrayList;

import static org.assertj.core.api.Assertions.assertThat;
import static org.awaitility.Awaitility.await;

@Import(TestcontainersConfiguration.class)
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT,
        properties = {"market.deadline-scan-interval=1h", "market.live-flush-interval=100ms"})
class LiveStreamTest {

    @Value("${local.server.port}")
    private int port;

    @Autowired
    private TradingService trading;

    @Autowired
    private MarketSagaService saga;

    @Autowired
    private LiveMarketHub hub;

    @Test
    void subscriberGetsASnapshotThenLiveUpdatesForTradesAndBookChanges() throws Exception {
        String type = "live-" + UUID.randomUUID();
        List<String> dataLines = new CopyOnWriteArrayList<>();
        HttpClient http = HttpClient.newHttpClient();
        HttpRequest request = HttpRequest.newBuilder(URI.create("http://localhost:" + port + "/market/" + type + "/stream"))
                .header("Accept", "text/event-stream").GET().build();
        HttpResponse<InputStream> response = http.send(request, HttpResponse.BodyHandlers.ofInputStream());
        Thread.ofVirtual().start(() -> {
            try (BufferedReader reader = new BufferedReader(new InputStreamReader(response.body(), StandardCharsets.UTF_8))) {
                String line;
                while ((line = reader.readLine()) != null) {
                    if (line.startsWith("data:")) {
                        dataLines.add(line);
                    }
                }
            } catch (Exception ignored) {
            }
        });

        await().atMost(Duration.ofSeconds(10)).until(() -> !dataLines.isEmpty());
        assertThat(hub.subscriberCount(type)).isEqualTo(1);

        Listing listing = trading.placeListing(UUID.randomUUID().toString(), "seller", UUID.randomUUID(), 777).value();
        saga.onItemReply(new ItemReply.ItemEscrowed(UUID.randomUUID(), listing.getListingId(), listing.getItemId(), type));

        await().atMost(Duration.ofSeconds(10)).until(() -> dataLines.stream().anyMatch(l -> l.contains("\"price\":777")));

        BuyOrder bid = trading.placeBuyOrder(UUID.randomUUID().toString(), "buyer", type, 800).value();
        saga.onWalletReply(new WalletReply.FundsHeld(UUID.randomUUID(), bid.getBuyOrderId()));

        await().atMost(Duration.ofSeconds(10)).until(() ->
                dataLines.stream().anyMatch(l -> l.contains("\"lastPrice\":777") && l.contains("\"asks\":[]")));
        response.body().close();
    }
}
