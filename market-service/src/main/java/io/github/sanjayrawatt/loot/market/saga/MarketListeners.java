package io.github.sanjayrawatt.loot.market.saga;

import io.github.sanjayrawatt.loot.contracts.ItemReply;
import io.github.sanjayrawatt.loot.contracts.Topics;
import io.github.sanjayrawatt.loot.contracts.WalletReply;
import org.springframework.kafka.annotation.KafkaListener;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;
import tools.jackson.databind.json.JsonMapper;

@Component
class MarketListeners {

    private final MarketSagaService saga;
    private final JsonMapper json;

    MarketListeners(MarketSagaService saga, JsonMapper json) {
        this.saga = saga;
        this.json = json;
    }

    @KafkaListener(topics = Topics.ITEM_REPLIES, groupId = "market-service")
    void onItemReply(String payload) {
        saga.onItemReply(json.readValue(payload, ItemReply.class));
    }

    @KafkaListener(topics = Topics.WALLET_REPLIES, groupId = "market-service")
    void onWalletReply(String payload) {
        saga.onWalletReply(json.readValue(payload, WalletReply.class));
    }

    @Scheduled(fixedDelayString = "${market.deadline-scan-interval:1s}")
    void scanDeadlines() {
        int processed;
        do {
            processed = saga.processDeadlines();
        } while (processed > 0);
    }
}
