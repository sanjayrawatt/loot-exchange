package io.github.sanjayrawatt.checkout.inventory;

import io.github.sanjayrawatt.checkout.contracts.InventoryCommand;
import io.github.sanjayrawatt.checkout.contracts.InventoryCommand.Line;
import io.github.sanjayrawatt.checkout.contracts.InventoryCommand.ReleaseStock;
import io.github.sanjayrawatt.checkout.contracts.InventoryCommand.ReserveStock;
import io.github.sanjayrawatt.checkout.contracts.InventoryReply;
import io.github.sanjayrawatt.checkout.inventory.domain.Product;
import io.github.sanjayrawatt.checkout.inventory.domain.ProductRepository;
import io.github.sanjayrawatt.checkout.inventory.domain.ReservationRepository;
import io.github.sanjayrawatt.checkout.inventory.domain.ReservationStatus;
import io.github.sanjayrawatt.checkout.inventory.service.InventoryCommandHandler;
import io.github.sanjayrawatt.checkout.messaging.OutboxRepository;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import tools.jackson.databind.json.JsonMapper;

import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;

import static org.assertj.core.api.Assertions.assertThat;

@Import(TestcontainersConfiguration.class)
@SpringBootTest
class InventoryCommandHandlerTest {

    @Autowired
    private InventoryCommandHandler handler;

    @Autowired
    private ProductRepository products;

    @Autowired
    private ReservationRepository reservations;

    @Autowired
    private OutboxRepository outbox;

    @Autowired
    private JsonMapper json;

    private String product(int available) {
        String id = "p-" + UUID.randomUUID();
        products.save(new Product(id, available));
        return id;
    }

    private ReserveStock reserve(UUID orderId, String productId, int qty) {
        return new ReserveStock(UUID.randomUUID(), orderId, List.of(new Line(productId, qty)));
    }

    private List<InventoryReply> repliesFor(UUID orderId) {
        return outbox.findAll().stream()
                .filter(m -> m.getMessageKey().equals(orderId.toString()))
                .map(m -> json.readValue(m.getPayload(), InventoryReply.class))
                .toList();
    }

    @Test
    void reservesWhenEnoughStock() {
        String p = product(10);
        UUID order = UUID.randomUUID();

        handler.handle(reserve(order, p, 3));

        assertThat(products.findById(p).orElseThrow().getAvailable()).isEqualTo(7);
        assertThat(products.findById(p).orElseThrow().getReserved()).isEqualTo(3);
        assertThat(reservations.findById(order).orElseThrow().getStatus()).isEqualTo(ReservationStatus.RESERVED);
        assertThat(repliesFor(order)).singleElement().isInstanceOf(InventoryReply.StockReserved.class);
    }

    @Test
    void rejectsWhenStockTooLowAndLeavesStockUntouched() {
        String p = product(2);
        UUID order = UUID.randomUUID();

        handler.handle(reserve(order, p, 3));

        assertThat(products.findById(p).orElseThrow().getAvailable()).isEqualTo(2);
        assertThat(repliesFor(order)).singleElement()
                .isInstanceOfSatisfying(InventoryReply.StockRejected.class,
                        r -> assertThat(r.reason()).contains("not enough stock"));
    }

    @Test
    void rejectsWholeOrderIfAnyLineFails() {
        String ok = product(5);
        String low = product(0);
        UUID order = UUID.randomUUID();

        handler.handle(new ReserveStock(UUID.randomUUID(), order, List.of(new Line(ok, 1), new Line(low, 1))));

        assertThat(products.findById(ok).orElseThrow().getAvailable()).isEqualTo(5);
        assertThat(reservations.findById(order).orElseThrow().getStatus()).isEqualTo(ReservationStatus.REJECTED);
    }

    @Test
    void rejectsUnknownProduct() {
        UUID order = UUID.randomUUID();

        handler.handle(reserve(order, "no-such-product", 1));

        assertThat(repliesFor(order)).singleElement()
                .isInstanceOfSatisfying(InventoryReply.StockRejected.class,
                        r -> assertThat(r.reason()).contains("unknown product"));
    }

    @Test
    void duplicateDeliveryIsProcessedOnce() {
        String p = product(10);
        UUID order = UUID.randomUUID();
        ReserveStock cmd = reserve(order, p, 4);

        handler.handle(cmd);
        handler.handle(cmd);

        assertThat(products.findById(p).orElseThrow().getAvailable()).isEqualTo(6);
        assertThat(repliesFor(order)).hasSize(1);
    }

    @Test
    void retryWithNewMessageIdRepliesAgainWithoutReservingTwice() {
        String p = product(10);
        UUID order = UUID.randomUUID();

        handler.handle(reserve(order, p, 4));
        handler.handle(reserve(order, p, 4));

        assertThat(products.findById(p).orElseThrow().getAvailable()).isEqualTo(6);
        assertThat(repliesFor(order)).hasSize(2).allMatch(r -> r instanceof InventoryReply.StockReserved);
    }

    @Test
    void releaseGivesStockBack() {
        String p = product(10);
        UUID order = UUID.randomUUID();
        handler.handle(reserve(order, p, 4));

        handler.handle(new ReleaseStock(UUID.randomUUID(), order));
        handler.handle(new ReleaseStock(UUID.randomUUID(), order));

        Product after = products.findById(p).orElseThrow();
        assertThat(after.getAvailable()).isEqualTo(10);
        assertThat(after.getReserved()).isZero();
        assertThat(reservations.findById(order).orElseThrow().getStatus()).isEqualTo(ReservationStatus.RELEASED);
    }

    @Test
    void releaseBeforeReserveBlocksTheLateReserve() {
        String p = product(10);
        UUID order = UUID.randomUUID();

        handler.handle(new ReleaseStock(UUID.randomUUID(), order));
        handler.handle(reserve(order, p, 4));

        assertThat(products.findById(p).orElseThrow().getAvailable()).isEqualTo(10);
        assertThat(repliesFor(order)).last().isInstanceOf(InventoryReply.StockRejected.class);
    }

    @Test
    void twentyConcurrentOrdersForFiveUnitsReserveExactlyFive() throws Exception {
        String p = product(5);
        int orders = 20;
        CountDownLatch gate = new CountDownLatch(1);
        List<UUID> orderIds = new ArrayList<>();

        try (ExecutorService pool = Executors.newVirtualThreadPerTaskExecutor()) {
            List<Future<?>> futures = new ArrayList<>();
            for (int i = 0; i < orders; i++) {
                UUID order = UUID.randomUUID();
                orderIds.add(order);
                futures.add(pool.submit(() -> {
                    gate.await();
                    handler.handle(reserve(order, p, 1));
                    return null;
                }));
            }
            gate.countDown();
            for (Future<?> f : futures) {
                f.get();
            }
        }

        Product after = products.findById(p).orElseThrow();
        assertThat(after.getAvailable()).isZero();
        assertThat(after.getReserved()).isEqualTo(5);
        long reserved = orderIds.stream()
                .filter(id -> reservations.findById(id).orElseThrow().getStatus() == ReservationStatus.RESERVED)
                .count();
        assertThat(reserved).isEqualTo(5);
    }
}
