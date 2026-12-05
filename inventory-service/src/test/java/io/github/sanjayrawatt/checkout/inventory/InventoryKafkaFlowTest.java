package io.github.sanjayrawatt.checkout.inventory;

import io.github.sanjayrawatt.checkout.contracts.InventoryCommand;
import io.github.sanjayrawatt.checkout.contracts.InventoryReply;
import io.github.sanjayrawatt.checkout.contracts.Topics;
import io.github.sanjayrawatt.checkout.inventory.domain.Product;
import io.github.sanjayrawatt.checkout.inventory.domain.ProductRepository;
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
import java.util.ArrayList;
import java.util.List;
import java.util.Properties;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.awaitility.Awaitility.await;

@Import(TestcontainersConfiguration.class)
@SpringBootTest
class InventoryKafkaFlowTest {

    @Autowired
    private KafkaTemplate<String, String> kafka;

    @Autowired
    private ConsumerFactory<String, String> consumerFactory;

    @Autowired
    private ProductRepository products;

    @Autowired
    private JsonMapper json;

    @Test
    void reserveCommandOnKafkaProducesReplyOnKafka() throws Exception {
        String p = "kafka-" + UUID.randomUUID();
        products.save(new Product(p, 3));
        UUID order = UUID.randomUUID();
        var cmd = new InventoryCommand.ReserveStock(UUID.randomUUID(), order, List.of(new InventoryCommand.Line(p, 2)));

        kafka.send(Topics.INVENTORY_COMMANDS, order.toString(),
                json.writerFor(InventoryCommand.class).writeValueAsString(cmd)).get();

        Properties overrides = new Properties();
        overrides.put(ConsumerConfig.AUTO_OFFSET_RESET_CONFIG, "earliest");
        try (Consumer<String, String> consumer = consumerFactory.createConsumer(
                "test-" + UUID.randomUUID(), null, null, overrides)) {
            consumer.subscribe(List.of(Topics.INVENTORY_REPLIES));
            List<ConsumerRecord<String, String>> got = new ArrayList<>();
            await().atMost(Duration.ofSeconds(30)).untilAsserted(() -> {
                consumer.poll(Duration.ofMillis(200)).forEach(got::add);
                assertThat(got).anyMatch(r -> r.key().equals(order.toString()));
            });
            String payload = got.stream().filter(r -> r.key().equals(order.toString())).findFirst().orElseThrow().value();
            assertThat(json.readValue(payload, InventoryReply.class)).isInstanceOf(InventoryReply.StockReserved.class);
        }
        assertThat(products.findById(p).orElseThrow().getAvailable()).isEqualTo(1);
    }
}
