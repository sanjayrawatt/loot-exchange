package io.github.sanjayrawatt.checkout.order.messaging;

import io.github.sanjayrawatt.checkout.contracts.InventoryCommand;
import io.github.sanjayrawatt.checkout.contracts.Topics;
import io.github.sanjayrawatt.checkout.messaging.OutboxRepository;
import io.github.sanjayrawatt.checkout.order.TestcontainersConfiguration;
import io.github.sanjayrawatt.checkout.order.domain.Order;
import io.github.sanjayrawatt.checkout.order.domain.OrderRepository;
import io.github.sanjayrawatt.checkout.order.service.OrderService;
import io.github.sanjayrawatt.checkout.order.service.PlaceOrderCommand;
import org.apache.kafka.clients.consumer.Consumer;
import org.apache.kafka.clients.consumer.ConsumerConfig;
import org.apache.kafka.clients.consumer.ConsumerRecord;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.kafka.core.ConsumerFactory;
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
class OutboxIntegrationTest {

    @Autowired
    private OrderService orderService;

    @Autowired
    private OrderRepository orders;

    @Autowired
    private OutboxRepository outbox;

    @Autowired
    private JsonMapper json;

    @Autowired
    private ConsumerFactory<String, String> consumerFactory;

    @Test
    void newOrderIsPublishedAsReserveStockCommand() {
        Order order = orderService.placeOrder(new PlaceOrderCommand("outbox-1", "c9",
                List.of(new Order.NewItem("p1", 3, 100)))).order();

        await().atMost(Duration.ofSeconds(20)).untilAsserted(() -> {
            assertThat(outbox.countByPublishedAtIsNull()).isZero();
        });

        Properties overrides = new Properties();
        overrides.put(ConsumerConfig.AUTO_OFFSET_RESET_CONFIG, "earliest");
        try (Consumer<String, String> consumer = consumerFactory.createConsumer(
                "test-" + UUID.randomUUID(), null, null, overrides)) {
            consumer.subscribe(List.of(Topics.INVENTORY_COMMANDS));
            List<ConsumerRecord<String, String>> received = new ArrayList<>();

            await().atMost(Duration.ofSeconds(20)).untilAsserted(() -> {
                consumer.poll(Duration.ofMillis(200)).forEach(received::add);
                assertThat(received).anyMatch(r -> r.key().equals(order.getId().toString()));
            });

            ConsumerRecord<String, String> record = received.stream()
                    .filter(r -> r.key().equals(order.getId().toString()))
                    .findFirst().orElseThrow();
            InventoryCommand cmd = json.readValue(record.value(), InventoryCommand.class);
            assertThat(cmd).isInstanceOfSatisfying(InventoryCommand.ReserveStock.class, reserve ->
                    assertThat(reserve.lines()).containsExactly(new InventoryCommand.Line("p1", 3)));
        }
    }

    @Test
    void orderAndOutboxRowAreSavedTogether() {
        long ordersBefore = orders.count();
        long outboxBefore = outbox.count();

        orderService.placeOrder(new PlaceOrderCommand("outbox-2", "c9", List.of(new Order.NewItem("p1", 1, 100))));
        orderService.placeOrder(new PlaceOrderCommand("outbox-2", "c9", List.of(new Order.NewItem("p1", 1, 100))));

        assertThat(orders.count()).isEqualTo(ordersBefore + 1);
        assertThat(outbox.count()).isEqualTo(outboxBefore + 1);
    }
}
