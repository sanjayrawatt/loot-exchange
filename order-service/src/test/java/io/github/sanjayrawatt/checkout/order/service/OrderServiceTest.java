package io.github.sanjayrawatt.checkout.order.service;

import io.github.sanjayrawatt.checkout.contracts.InventoryCommand;
import io.github.sanjayrawatt.checkout.order.domain.InvalidOrderException;
import io.github.sanjayrawatt.checkout.order.domain.Order;
import io.github.sanjayrawatt.checkout.order.domain.Order.NewItem;
import io.github.sanjayrawatt.checkout.order.domain.OrderRepository;
import io.github.sanjayrawatt.checkout.order.domain.OrderEventRepository;
import io.github.sanjayrawatt.checkout.order.domain.OrderStatus;
import io.github.sanjayrawatt.checkout.order.saga.CheckoutSaga;
import io.github.sanjayrawatt.checkout.order.saga.SagaProperties;
import io.github.sanjayrawatt.checkout.order.saga.SagaRecorder;
import io.github.sanjayrawatt.checkout.order.saga.SagaStep;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.transaction.support.TransactionCallback;
import org.springframework.transaction.support.TransactionTemplate;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

class OrderServiceTest {

    private static final Instant NOW = Instant.parse("2026-12-05T10:00:00Z");

    private OrderRepository repo;
    private SagaRecorder recorder;
    private OrderService service;

    @BeforeEach
    void setUp() {
        repo = mock(OrderRepository.class);
        recorder = mock(SagaRecorder.class);
        TransactionTemplate tx = mock(TransactionTemplate.class);
        when(tx.execute(any())).thenAnswer(inv -> inv.<TransactionCallback<?>>getArgument(0).doInTransaction(null));
        var saga = new CheckoutSaga(new SagaProperties(Duration.ofSeconds(30), Duration.ofSeconds(10)));
        service = new OrderService(repo, mock(OrderEventRepository.class), saga, recorder, tx,
                Clock.fixed(NOW, ZoneOffset.UTC));
    }

    private PlaceOrderCommand command(String key, int qty) {
        return new PlaceOrderCommand(key, "c1", List.of(new NewItem("p1", qty, 250), new NewItem("p2", 1, 100)));
    }

    @Test
    void newKeyCreatesPendingOrderWithTotal() {
        when(repo.findByCustomerIdAndIdempotencyKey("c1", "k1")).thenReturn(Optional.empty());
        when(repo.saveAndFlush(any(Order.class))).thenAnswer(inv -> inv.getArgument(0));

        PlaceOrderResult result = service.placeOrder(command("k1", 2));

        assertThat(result.created()).isTrue();
        assertThat(result.order().getStatus()).isEqualTo(OrderStatus.PENDING);
        assertThat(result.order().getTotalPaise()).isEqualTo(600);
        assertThat(result.order().getCreatedAt()).isEqualTo(NOW);

        assertThat(result.order().getDeadlineAt()).isEqualTo(NOW.plusSeconds(30));
        ArgumentCaptor<SagaStep> step = ArgumentCaptor.forClass(SagaStep.class);
        verify(recorder).record(eq(result.order()), step.capture(), eq(NOW));
        assertThat(step.getValue().inventoryCommands()).singleElement()
                .isInstanceOfSatisfying(InventoryCommand.ReserveStock.class, cmd -> {
            assertThat(cmd.orderId()).isEqualTo(result.order().getId());
            assertThat(cmd.lines()).containsExactlyInAnyOrder(
                    new InventoryCommand.Line("p1", 2), new InventoryCommand.Line("p2", 1));
        });
    }

    @Test
    void sameKeySameBodyReplaysWithoutSaving() {
        PlaceOrderCommand cmd = command("k1", 2);
        Order existing = Order.place("c1", "k1", RequestHasher.hash(cmd), cmd.items(), NOW);
        when(repo.findByCustomerIdAndIdempotencyKey("c1", "k1")).thenReturn(Optional.of(existing));

        PlaceOrderResult result = service.placeOrder(cmd);

        assertThat(result.created()).isFalse();
        assertThat(result.order()).isSameAs(existing);
        verify(repo, never()).saveAndFlush(any());
        verifyNoInteractions(recorder);
    }

    @Test
    void sameKeyDifferentBodyIsRejected() {
        PlaceOrderCommand first = command("k1", 2);
        Order existing = Order.place("c1", "k1", RequestHasher.hash(first), first.items(), NOW);
        when(repo.findByCustomerIdAndIdempotencyKey("c1", "k1")).thenReturn(Optional.of(existing));

        assertThatThrownBy(() -> service.placeOrder(command("k1", 3)))
                .isInstanceOf(IdempotencyKeyReusedException.class);
    }

    @Test
    void losingTheInsertRaceReturnsTheWinner() {
        PlaceOrderCommand cmd = command("k1", 2);
        Order winner = Order.place("c1", "k1", RequestHasher.hash(cmd), cmd.items(), NOW);
        when(repo.findByCustomerIdAndIdempotencyKey("c1", "k1")).thenReturn(Optional.empty(), Optional.of(winner));
        when(repo.saveAndFlush(any(Order.class))).thenThrow(new DataIntegrityViolationException("uq"));

        PlaceOrderResult result = service.placeOrder(cmd);

        assertThat(result.created()).isFalse();
        assertThat(result.order()).isSameAs(winner);
    }

    @Test
    void duplicateProductsAreRejected() {
        when(repo.findByCustomerIdAndIdempotencyKey("c1", "k1")).thenReturn(Optional.empty());
        var cmd = new PlaceOrderCommand("k1", "c1", List.of(new NewItem("p1", 1, 1), new NewItem("p1", 2, 1)));

        assertThatThrownBy(() -> service.placeOrder(cmd)).isInstanceOf(InvalidOrderException.class);
    }
}
