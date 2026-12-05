package io.github.sanjayrawatt.checkout.payment;

import io.github.sanjayrawatt.checkout.contracts.PaymentCommand.ChargePayment;
import io.github.sanjayrawatt.checkout.contracts.PaymentCommand.RefundPayment;
import io.github.sanjayrawatt.checkout.contracts.PaymentReply;
import io.github.sanjayrawatt.checkout.messaging.OutboxRepository;
import io.github.sanjayrawatt.checkout.payment.domain.PaymentRepository;
import io.github.sanjayrawatt.checkout.payment.domain.PaymentStatus;
import io.github.sanjayrawatt.checkout.payment.domain.Wallet;
import io.github.sanjayrawatt.checkout.payment.domain.WalletRepository;
import io.github.sanjayrawatt.checkout.payment.service.PaymentCommandHandler;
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
class PaymentCommandHandlerTest {

    @Autowired
    private PaymentCommandHandler handler;

    @Autowired
    private WalletRepository wallets;

    @Autowired
    private PaymentRepository payments;

    @Autowired
    private OutboxRepository outbox;

    @Autowired
    private JsonMapper json;

    private String wallet(long balance) {
        String id = "c-" + UUID.randomUUID();
        wallets.save(new Wallet(id, balance));
        return id;
    }

    private long balance(String customer) {
        return wallets.findById(customer).orElseThrow().getBalancePaise();
    }

    private ChargePayment charge(UUID order, String customer, long amount) {
        return new ChargePayment(UUID.randomUUID(), order, customer, amount);
    }

    private List<PaymentReply> repliesFor(UUID orderId) {
        return outbox.findAll().stream()
                .filter(m -> m.getMessageKey().equals(orderId.toString()))
                .map(m -> json.readValue(m.getPayload(), PaymentReply.class))
                .toList();
    }

    @Test
    void chargesWhenBalanceIsEnough() {
        String c = wallet(1_000);
        UUID order = UUID.randomUUID();

        handler.handle(charge(order, c, 600));

        assertThat(balance(c)).isEqualTo(400);
        assertThat(payments.findById(order).orElseThrow().getStatus()).isEqualTo(PaymentStatus.CHARGED);
        assertThat(repliesFor(order)).singleElement().isInstanceOf(PaymentReply.PaymentCharged.class);
    }

    @Test
    void declinesOnInsufficientFunds() {
        String c = wallet(100);
        UUID order = UUID.randomUUID();

        handler.handle(charge(order, c, 600));

        assertThat(balance(c)).isEqualTo(100);
        assertThat(repliesFor(order)).singleElement()
                .isInstanceOfSatisfying(PaymentReply.PaymentDeclined.class,
                        r -> assertThat(r.reason()).isEqualTo("insufficient funds"));
    }

    @Test
    void declinesWhenNoWallet() {
        UUID order = UUID.randomUUID();

        handler.handle(charge(order, "ghost", 1));

        assertThat(repliesFor(order)).singleElement().isInstanceOf(PaymentReply.PaymentDeclined.class);
    }

    @Test
    void duplicateDeliveryChargesOnce() {
        String c = wallet(1_000);
        UUID order = UUID.randomUUID();
        ChargePayment cmd = charge(order, c, 300);

        handler.handle(cmd);
        handler.handle(cmd);

        assertThat(balance(c)).isEqualTo(700);
        assertThat(repliesFor(order)).hasSize(1);
    }

    @Test
    void retryWithNewMessageIdNeverChargesTwice() {
        String c = wallet(1_000);
        UUID order = UUID.randomUUID();

        handler.handle(charge(order, c, 300));
        handler.handle(charge(order, c, 300));

        assertThat(balance(c)).isEqualTo(700);
        List<PaymentReply> replies = repliesFor(order);
        assertThat(replies).hasSize(2).allMatch(r -> r instanceof PaymentReply.PaymentCharged);
        assertThat(replies.stream().map(r -> ((PaymentReply.PaymentCharged) r).paymentId()).distinct()).hasSize(1);
    }

    @Test
    void refundReturnsMoneyOnce() {
        String c = wallet(1_000);
        UUID order = UUID.randomUUID();
        handler.handle(charge(order, c, 300));

        handler.handle(new RefundPayment(UUID.randomUUID(), order));
        handler.handle(new RefundPayment(UUID.randomUUID(), order));

        assertThat(balance(c)).isEqualTo(1_000);
        assertThat(payments.findById(order).orElseThrow().getStatus()).isEqualTo(PaymentStatus.REFUNDED);
    }

    @Test
    void refundBeforeChargeBlocksTheLateCharge() {
        String c = wallet(1_000);
        UUID order = UUID.randomUUID();

        handler.handle(new RefundPayment(UUID.randomUUID(), order));
        handler.handle(charge(order, c, 300));

        assertThat(balance(c)).isEqualTo(1_000);
        assertThat(repliesFor(order)).last().isInstanceOf(PaymentReply.PaymentDeclined.class);
    }

    @Test
    void twentyConcurrentChargesNeverOverdraw() throws Exception {
        String c = wallet(500);
        CountDownLatch gate = new CountDownLatch(1);
        List<UUID> orders = new ArrayList<>();

        try (ExecutorService pool = Executors.newVirtualThreadPerTaskExecutor()) {
            List<Future<?>> futures = new ArrayList<>();
            for (int i = 0; i < 20; i++) {
                UUID order = UUID.randomUUID();
                orders.add(order);
                futures.add(pool.submit(() -> {
                    gate.await();
                    handler.handle(charge(order, c, 100));
                    return null;
                }));
            }
            gate.countDown();
            for (Future<?> f : futures) {
                f.get();
            }
        }

        assertThat(balance(c)).isZero();
        long charged = orders.stream()
                .filter(o -> payments.findById(o).orElseThrow().getStatus() == PaymentStatus.CHARGED)
                .count();
        assertThat(charged).isEqualTo(5);
    }
}
