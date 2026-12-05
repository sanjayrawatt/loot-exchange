package io.github.sanjayrawatt.checkout.order.saga;

import io.github.sanjayrawatt.checkout.contracts.InventoryCommand;
import io.github.sanjayrawatt.checkout.contracts.InventoryReply;
import io.github.sanjayrawatt.checkout.contracts.PaymentCommand;
import io.github.sanjayrawatt.checkout.contracts.PaymentReply;
import io.github.sanjayrawatt.checkout.contracts.Topics;
import io.github.sanjayrawatt.checkout.order.TestcontainersConfiguration;
import io.micrometer.core.instrument.MeterRegistry;
import io.github.sanjayrawatt.checkout.order.domain.Order;
import io.github.sanjayrawatt.checkout.order.domain.OrderEventRepository;
import io.github.sanjayrawatt.checkout.order.domain.OrderRepository;
import io.github.sanjayrawatt.checkout.order.domain.OrderStatus;
import io.github.sanjayrawatt.checkout.order.service.OrderService;
import io.github.sanjayrawatt.checkout.order.service.PlaceOrderCommand;
import org.apache.kafka.clients.consumer.Consumer;
import org.apache.kafka.clients.consumer.ConsumerConfig;
import org.apache.kafka.clients.consumer.ConsumerRecord;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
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
@SpringBootTest(properties = {"saga.step-timeout=3s", "saga.compensation-retry=2s"})
class OrderSagaIntegrationTest {

    private static final Duration WAIT = Duration.ofSeconds(30);

    @Autowired
    private OrderService orderService;

    @Autowired
    private OrderRepository orders;

    @Autowired
    private OrderEventRepository events;

    @Autowired
    private KafkaTemplate<String, String> kafka;

    @Autowired
    private ConsumerFactory<String, String> consumerFactory;

    @Autowired
    private JsonMapper json;

    @Autowired
    private MeterRegistry meters;

    private Consumer<String, String> consumer;
    private final List<ConsumerRecord<String, String>> seen = new ArrayList<>();

    @BeforeEach
    void subscribe() {
        Properties overrides = new Properties();
        overrides.put(ConsumerConfig.AUTO_OFFSET_RESET_CONFIG, "earliest");
        consumer = consumerFactory.createConsumer("fake-participants-" + UUID.randomUUID(), null, null, overrides);
        consumer.subscribe(List.of(Topics.INVENTORY_COMMANDS, Topics.PAYMENT_COMMANDS,
                Topics.INVENTORY_REPLIES + ".DLT"));
    }

    @AfterEach
    void close() {
        consumer.close();
    }

    private Order place(String key) {
        return orderService.placeOrder(new PlaceOrderCommand(key + "-" + UUID.randomUUID(), "c1",
                List.of(new Order.NewItem("p1", 2, 250)))).order();
    }

    private <T> T awaitCommand(String topic, UUID orderId, Class<T> contract, Class<? extends T> type) {
        List<T> found = new ArrayList<>();
        await().atMost(WAIT).untilAsserted(() -> {
            consumer.poll(Duration.ofMillis(200)).forEach(seen::add);
            found.clear();
            seen.stream()
                    .filter(r -> r.topic().equals(topic) && r.key().equals(orderId.toString()))
                    .map(r -> json.readValue(r.value(), contract))
                    .filter(type::isInstance)
                    .forEach(found::add);
            assertThat(found).isNotEmpty();
        });
        return found.getFirst();
    }

    private long countCommands(String topic, UUID orderId) {
        return seen.stream().filter(r -> r.topic().equals(topic) && r.key().equals(orderId.toString())).count();
    }

    private void reply(String topic, Class<?> contract, Object message, UUID orderId) throws Exception {
        kafka.send(topic, orderId.toString(), json.writerFor(contract).writeValueAsString(message)).get();
    }

    private void awaitStatus(UUID orderId, OrderStatus status) {
        await().atMost(WAIT).untilAsserted(() ->
                assertThat(orders.findById(orderId).orElseThrow().getStatus()).isEqualTo(status));
    }

    @Test
    void happyPathConfirmsOrder() throws Exception {
        Order order = place("happy");

        awaitCommand(Topics.INVENTORY_COMMANDS, order.getId(), InventoryCommand.class, InventoryCommand.ReserveStock.class);
        reply(Topics.INVENTORY_REPLIES, InventoryReply.class,
                new InventoryReply.StockReserved(UUID.randomUUID(), order.getId()), order.getId());

        PaymentCommand.ChargePayment charge = (PaymentCommand.ChargePayment) awaitCommand(Topics.PAYMENT_COMMANDS,
                order.getId(), PaymentCommand.class, PaymentCommand.ChargePayment.class);
        assertThat(charge.amountPaise()).isEqualTo(500);
        assertThat(charge.customerId()).isEqualTo("c1");

        reply(Topics.PAYMENT_REPLIES, PaymentReply.class,
                new PaymentReply.PaymentCharged(UUID.randomUUID(), order.getId(), UUID.randomUUID()), order.getId());

        awaitStatus(order.getId(), OrderStatus.CONFIRMED);
        assertThat(events.findByOrderIdOrderByIdAsc(order.getId()))
                .extracting(e -> e.getStatusAfter())
                .containsExactly("PENDING", "STOCK_RESERVED", "CONFIRMED");
        await().atMost(WAIT).untilAsserted(() -> assertThat(
                meters.find("checkout.saga.duration").tag("outcome", "confirmed").timer()).isNotNull());
    }

    @Test
    void paymentDeclinedReleasesStockAndCancels() throws Exception {
        Order order = place("declined");
        reply(Topics.INVENTORY_REPLIES, InventoryReply.class,
                new InventoryReply.StockReserved(UUID.randomUUID(), order.getId()), order.getId());
        awaitCommand(Topics.PAYMENT_COMMANDS, order.getId(), PaymentCommand.class, PaymentCommand.ChargePayment.class);

        reply(Topics.PAYMENT_REPLIES, PaymentReply.class,
                new PaymentReply.PaymentDeclined(UUID.randomUUID(), order.getId(), "insufficient funds"), order.getId());

        awaitCommand(Topics.INVENTORY_COMMANDS, order.getId(), InventoryCommand.class, InventoryCommand.ReleaseStock.class);
        awaitStatus(order.getId(), OrderStatus.CANCELLING);

        reply(Topics.INVENTORY_REPLIES, InventoryReply.class,
                new InventoryReply.StockReleased(UUID.randomUUID(), order.getId()), order.getId());

        awaitStatus(order.getId(), OrderStatus.CANCELLED);
        assertThat(orders.findById(order.getId()).orElseThrow().getCancelReason()).isEqualTo("insufficient funds");
    }

    @Test
    void noReplyTimesOutAndCompensates() throws Exception {
        Order order = place("timeout");

        awaitCommand(Topics.INVENTORY_COMMANDS, order.getId(), InventoryCommand.class, InventoryCommand.ReleaseStock.class);
        awaitStatus(order.getId(), OrderStatus.CANCELLING);

        reply(Topics.INVENTORY_REPLIES, InventoryReply.class,
                new InventoryReply.StockReleased(UUID.randomUUID(), order.getId()), order.getId());

        awaitStatus(order.getId(), OrderStatus.CANCELLED);
        assertThat(orders.findById(order.getId()).orElseThrow().getCancelReason()).contains("timed out");
    }

    @Test
    void duplicateReplyDoesNotChargeTwice() throws Exception {
        Order order = place("dup");
        var reserved = new InventoryReply.StockReserved(UUID.randomUUID(), order.getId());

        reply(Topics.INVENTORY_REPLIES, InventoryReply.class, reserved, order.getId());
        reply(Topics.INVENTORY_REPLIES, InventoryReply.class, reserved, order.getId());
        reply(Topics.INVENTORY_REPLIES, InventoryReply.class,
                new InventoryReply.StockReserved(UUID.randomUUID(), order.getId()), order.getId());

        awaitCommand(Topics.PAYMENT_COMMANDS, order.getId(), PaymentCommand.class, PaymentCommand.ChargePayment.class);
        Thread.sleep(1_500);
        consumer.poll(Duration.ofMillis(500)).forEach(seen::add);

        assertThat(countCommands(Topics.PAYMENT_COMMANDS, order.getId())).isEqualTo(1);
    }

    @Test
    void poisonReplyGoesToDeadLetterTopic() throws Exception {
        UUID key = UUID.randomUUID();

        kafka.send(Topics.INVENTORY_REPLIES, key.toString(), "this is not json").get();

        await().atMost(WAIT).untilAsserted(() -> {
            consumer.poll(Duration.ofMillis(200)).forEach(seen::add);
            assertThat(seen).anyMatch(r -> r.topic().equals(Topics.INVENTORY_REPLIES + ".DLT")
                    && r.key().equals(key.toString()));
        });
    }
}
