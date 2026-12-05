package io.github.sanjayrawatt.loot.item;

import io.github.sanjayrawatt.loot.contracts.ItemCommand;
import io.github.sanjayrawatt.loot.contracts.ItemReply;
import io.github.sanjayrawatt.loot.contracts.Topics;
import io.github.sanjayrawatt.loot.item.domain.Item;
import io.github.sanjayrawatt.loot.item.domain.ItemRepository;
import io.github.sanjayrawatt.loot.item.domain.ItemType;
import io.github.sanjayrawatt.loot.item.domain.ItemTypeRepository;
import org.apache.kafka.clients.consumer.Consumer;
import org.apache.kafka.clients.consumer.ConsumerConfig;
import org.apache.kafka.clients.consumer.ConsumerRecord;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.kafka.core.ConsumerFactory;
import org.springframework.kafka.core.KafkaTemplate;
import tools.jackson.databind.json.JsonMapper;

import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Properties;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.awaitility.Awaitility.await;

@Import(TestcontainersConfiguration.class)
@SpringBootTest
class ItemKafkaFlowTest {

    @Autowired
    private KafkaTemplate<String, String> kafka;

    @Autowired
    private ConsumerFactory<String, String> consumerFactory;

    @Autowired
    private ItemTypeRepository types;

    @Autowired
    private ItemRepository items;

    @Autowired
    private JsonMapper json;

    @Test
    void escrowCommandOnKafkaProducesReplyOnKafka() throws Exception {
        types.save(new ItemType("kafka-shield", "Kafka Shield", "RARE"));
        Item item = items.save(Item.mint("kafka-shield", "alice", Instant.now()));
        UUID listing = UUID.randomUUID();
        var cmd = new ItemCommand.EscrowItem(UUID.randomUUID(), listing, item.getItemId(), "alice");

        kafka.send(Topics.ITEM_COMMANDS, listing.toString(),
                json.writerFor(ItemCommand.class).writeValueAsString(cmd)).get();

        Properties overrides = new Properties();
        overrides.put(ConsumerConfig.AUTO_OFFSET_RESET_CONFIG, "earliest");
        try (Consumer<String, String> consumer = consumerFactory.createConsumer(
                "test-" + UUID.randomUUID(), null, null, overrides)) {
            consumer.subscribe(List.of(Topics.ITEM_REPLIES));
            List<ConsumerRecord<String, String>> got = new ArrayList<>();
            await().atMost(Duration.ofSeconds(30)).untilAsserted(() -> {
                consumer.poll(Duration.ofMillis(200)).forEach(got::add);
                assertThat(got).anyMatch(r -> r.key().equals(listing.toString()));
            });
            String payload = got.stream().filter(r -> r.key().equals(listing.toString())).findFirst().orElseThrow().value();
            assertThat(json.readValue(payload, ItemReply.class)).isInstanceOf(ItemReply.ItemEscrowed.class);
        }
    }
}
