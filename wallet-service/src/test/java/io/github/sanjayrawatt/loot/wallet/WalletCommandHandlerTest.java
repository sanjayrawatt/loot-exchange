package io.github.sanjayrawatt.loot.wallet;

import io.github.sanjayrawatt.loot.contracts.WalletCommand.CaptureHold;
import io.github.sanjayrawatt.loot.contracts.WalletCommand.HoldFunds;
import io.github.sanjayrawatt.loot.contracts.WalletCommand.ReleaseHold;
import io.github.sanjayrawatt.loot.contracts.WalletReply;
import io.github.sanjayrawatt.loot.messaging.OutboxRepository;
import io.github.sanjayrawatt.loot.wallet.domain.HoldRepository;
import io.github.sanjayrawatt.loot.wallet.domain.HoldStatus;
import io.github.sanjayrawatt.loot.wallet.domain.Wallet;
import io.github.sanjayrawatt.loot.wallet.domain.WalletRepository;
import io.github.sanjayrawatt.loot.wallet.service.WalletCommandHandler;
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
class WalletCommandHandlerTest {

    @Autowired
    private WalletCommandHandler handler;

    @Autowired
    private WalletRepository wallets;

    @Autowired
    private HoldRepository holds;

    @Autowired
    private OutboxRepository outbox;

    @Autowired
    private JsonMapper json;

    private String player(long coins) {
        String id = "p-" + UUID.randomUUID();
        wallets.save(new Wallet(id, coins));
        return id;
    }

    private Wallet wallet(String id) {
        return wallets.findById(id).orElseThrow();
    }

    private long total(String... ids) {
        long sum = 0;
        for (String id : ids) {
            Wallet w = wallets.findById(id).orElse(null);
            if (w != null) {
                sum += w.getAvailable() + w.getHeld();
            }
        }
        return sum;
    }

    private List<WalletReply> replies(UUID sagaId) {
        return outbox.findAll().stream()
                .filter(m -> m.getMessageKey().equals(sagaId.toString()))
                .map(m -> json.readValue(m.getPayload(), WalletReply.class))
                .toList();
    }

    private HoldFunds hold(UUID order, String player, long amount) {
        return new HoldFunds(UUID.randomUUID(), order, player, amount);
    }

    @Test
    void holdMovesCoinsFromAvailableToHeld() {
        String p = player(1_000);
        UUID order = UUID.randomUUID();

        handler.handle(hold(order, p, 600));

        assertThat(wallet(p).getAvailable()).isEqualTo(400);
        assertThat(wallet(p).getHeld()).isEqualTo(600);
        assertThat(replies(order)).singleElement().isInstanceOf(WalletReply.FundsHeld.class);
    }

    @Test
    void rejectsWhenNotEnoughCoinsOrNoWallet() {
        String p = player(100);
        UUID poor = UUID.randomUUID();
        UUID ghost = UUID.randomUUID();

        handler.handle(hold(poor, p, 600));
        handler.handle(hold(ghost, "ghost", 1));

        assertThat(wallet(p).getAvailable()).isEqualTo(100);
        assertThat(replies(poor)).singleElement().isInstanceOfSatisfying(WalletReply.HoldRejected.class,
                r -> assertThat(r.reason()).isEqualTo("not enough coins"));
        assertThat(replies(ghost)).singleElement().isInstanceOf(WalletReply.HoldRejected.class);
    }

    @Test
    void duplicateOrRetriedHoldIsHeldOnce() {
        String p = player(1_000);
        UUID order = UUID.randomUUID();
        HoldFunds cmd = hold(order, p, 300);

        handler.handle(cmd);
        handler.handle(cmd);
        handler.handle(hold(order, p, 300));

        assertThat(wallet(p).getHeld()).isEqualTo(300);
        assertThat(replies(order)).hasSize(2).allMatch(r -> r instanceof WalletReply.FundsHeld);
    }

    @Test
    void releaseReturnsHeldCoinsOnce() {
        String p = player(1_000);
        UUID order = UUID.randomUUID();
        handler.handle(hold(order, p, 300));

        handler.handle(new ReleaseHold(UUID.randomUUID(), order));
        handler.handle(new ReleaseHold(UUID.randomUUID(), order));

        assertThat(wallet(p).getAvailable()).isEqualTo(1_000);
        assertThat(wallet(p).getHeld()).isZero();
    }

    @Test
    void releaseBeforeHoldBlocksTheLateHold() {
        String p = player(1_000);
        UUID order = UUID.randomUUID();

        handler.handle(new ReleaseHold(UUID.randomUUID(), order));
        handler.handle(hold(order, p, 300));

        assertThat(wallet(p).getAvailable()).isEqualTo(1_000);
        assertThat(replies(order)).last().isInstanceOf(WalletReply.HoldRejected.class);
    }

    @Test
    void captureSplitsPriceFeeAndRefundAndConservesCoins() {
        String buyer = player(1_000);
        String seller = player(50);
        long feesBefore = wallets.findById(Wallet.MARKET_FEES).map(w -> w.getAvailable()).orElse(0L);
        UUID order = UUID.randomUUID();
        UUID trade = UUID.randomUUID();
        handler.handle(hold(order, buyer, 500));
        long before = total(buyer, seller) + feesBefore;

        handler.handle(new CaptureHold(UUID.randomUUID(), trade, order, seller, 400, 20));

        assertThat(wallet(buyer).getAvailable()).isEqualTo(600);
        assertThat(wallet(buyer).getHeld()).isZero();
        assertThat(wallet(seller).getAvailable()).isEqualTo(50 + 380);
        assertThat(wallet(Wallet.MARKET_FEES).getAvailable()).isEqualTo(feesBefore + 20);
        assertThat(total(buyer, seller, Wallet.MARKET_FEES)).isEqualTo(before);
        assertThat(holds.findById(order).orElseThrow().getStatus()).isEqualTo(HoldStatus.CAPTURED);
    }

    @Test
    void captureIsIdempotentPerTrade() {
        String buyer = player(1_000);
        String seller = player(0);
        UUID order = UUID.randomUUID();
        UUID trade = UUID.randomUUID();
        handler.handle(hold(order, buyer, 500));

        handler.handle(new CaptureHold(UUID.randomUUID(), trade, order, seller, 400, 20));
        handler.handle(new CaptureHold(UUID.randomUUID(), trade, order, seller, 400, 20));

        assertThat(wallet(seller).getAvailable()).isEqualTo(380);
        assertThat(replies(trade)).hasSize(2).allMatch(r -> r instanceof WalletReply.HoldCaptured);
    }

    @Test
    void cannotCaptureAReleasedHoldOrAboveTheHold() {
        String buyer = player(1_000);
        UUID released = UUID.randomUUID();
        UUID small = UUID.randomUUID();
        handler.handle(hold(released, buyer, 300));
        handler.handle(new ReleaseHold(UUID.randomUUID(), released));
        handler.handle(hold(small, buyer, 100));
        UUID t1 = UUID.randomUUID();
        UUID t2 = UUID.randomUUID();

        handler.handle(new CaptureHold(UUID.randomUUID(), t1, released, "s", 300, 15));
        handler.handle(new CaptureHold(UUID.randomUUID(), t2, small, "s", 300, 15));

        assertThat(replies(t1)).singleElement().isInstanceOf(WalletReply.CaptureRejected.class);
        assertThat(replies(t2)).singleElement().isInstanceOf(WalletReply.CaptureRejected.class);
        assertThat(wallet(buyer).getAvailable() + wallet(buyer).getHeld()).isEqualTo(1_000);
    }

    @Test
    void twentyConcurrentHoldsNeverOverdraw() throws Exception {
        String p = player(500);
        CountDownLatch gate = new CountDownLatch(1);
        List<UUID> orders = new ArrayList<>();

        try (ExecutorService pool = Executors.newVirtualThreadPerTaskExecutor()) {
            List<Future<?>> futures = new ArrayList<>();
            for (int i = 0; i < 20; i++) {
                UUID order = UUID.randomUUID();
                orders.add(order);
                futures.add(pool.submit(() -> {
                    gate.await();
                    handler.handle(hold(order, p, 100));
                    return null;
                }));
            }
            gate.countDown();
            for (Future<?> f : futures) {
                f.get();
            }
        }

        assertThat(wallet(p).getAvailable()).isZero();
        assertThat(wallet(p).getHeld()).isEqualTo(500);
        assertThat(orders.stream().filter(o -> holds.findById(o).orElseThrow().getStatus() == HoldStatus.HELD))
                .hasSize(5);
    }
}
