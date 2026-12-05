package io.github.sanjayrawatt.loot.market.saga;

import io.github.sanjayrawatt.loot.contracts.ItemCommand;
import io.github.sanjayrawatt.loot.contracts.ItemReply;
import io.github.sanjayrawatt.loot.contracts.WalletCommand;
import io.github.sanjayrawatt.loot.contracts.WalletReply;
import io.github.sanjayrawatt.loot.market.TestcontainersConfiguration;
import io.github.sanjayrawatt.loot.market.domain.OfferLeg;
import io.github.sanjayrawatt.loot.market.domain.OfferReservation;
import io.github.sanjayrawatt.loot.market.domain.OfferSide;
import io.github.sanjayrawatt.loot.market.domain.OfferStatus;
import io.github.sanjayrawatt.loot.market.domain.TradeOffer;
import io.github.sanjayrawatt.loot.market.service.ConflictException;
import io.github.sanjayrawatt.loot.market.service.ForbiddenException;
import io.github.sanjayrawatt.loot.market.service.InvalidOfferException;
import org.junit.jupiter.api.Test;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;

import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

@Import(TestcontainersConfiguration.class)
@SpringBootTest(properties = "market.deadline-scan-interval=1h")
class OfferSagaTest extends OfferTestSupport {

    private final UUID sword = UUID.randomUUID();
    private final UUID shield = UUID.randomUUID();
    private final UUID helmet = UUID.randomUUID();

    private TradeOffer offeredSwap() {
        TradeOffer offer = propose("rahul", List.of(sword), 100, "priya", List.of(shield, helmet), 0);
        reserveSide(offer, OfferSide.PROPOSER);
        return reload(offer);
    }

    @Test
    void proposingReservesOnlyTheProposersSide() {
        TradeOffer offer = propose("rahul", List.of(sword), 100, "priya", List.of(shield), 0);

        assertThat(itemCommandsFor(offer)).singleElement()
                .isInstanceOfSatisfying(ItemCommand.EscrowItem.class, c -> assertThat(c.itemId()).isEqualTo(sword));
        assertThat(walletCommandsFor(offer)).singleElement()
                .isInstanceOfSatisfying(WalletCommand.HoldFunds.class, c -> assertThat(c.amount()).isEqualTo(100));
        assertThat(status(offer)).isEqualTo(OfferStatus.ESCROWING_PROPOSER);
    }

    @Test
    void fullSwapMovesEveryItemAndTheCoins() {
        TradeOffer offer = offeredSwap();
        assertThat(offer.getStatus()).isEqualTo(OfferStatus.OFFERED);

        offerService.accept(offer.getOfferId(), "priya");
        assertThat(status(offer)).isEqualTo(OfferStatus.ESCROWING_RECIPIENT);
        reserveSide(offer, OfferSide.RECIPIENT);

        assertThat(status(offer)).isEqualTo(OfferStatus.SWAPPING);
        List<OfferLeg> offerLegs = legs.findByOfferId(offer.getOfferId());
        assertThat(offerLegs).hasSize(4);
        assertThat(offerLegs).filteredOn(OfferLeg::isItem)
                .extracting(l -> l.getItemId() + ":" + l.getFromPlayer() + "->" + l.getToPlayer())
                .containsExactlyInAnyOrder(sword + ":rahul->priya", shield + ":priya->rahul", helmet + ":priya->rahul");
        assertThat(walletCommandsFor(offer)).filteredOn(c -> c instanceof WalletCommand.CaptureHold).singleElement()
                .isInstanceOfSatisfying(WalletCommand.CaptureHold.class, c -> {
                    assertThat(c.sellerId()).isEqualTo("priya");
                    assertThat(c.price()).isEqualTo(100);
                    assertThat(c.fee()).isZero();
                });

        deliverAllLegs(offer);

        assertThat(status(offer)).isEqualTo(OfferStatus.COMPLETED);
    }

    @Test
    void proposerWithoutTheItemGetsEverythingReleased() {
        TradeOffer offer = propose("rahul", List.of(sword), 100, "priya", List.of(shield), 0);
        OfferReservation coins = side(offer, OfferSide.PROPOSER).stream().filter(r -> !r.isItem()).findFirst().orElseThrow();
        saga.onWalletReply(new WalletReply.FundsHeld(UUID.randomUUID(), coins.getReservationId()));

        saga.onItemReply(new ItemReply.EscrowRejected(UUID.randomUUID(), offer.getOfferId(), sword, "not the owner"));

        assertThat(status(offer)).isEqualTo(OfferStatus.RELEASING);
        assertThat(walletCommandsFor(offer)).last().isInstanceOf(WalletCommand.ReleaseHold.class);
        assertThat(itemCommandsFor(offer)).noneMatch(c -> c instanceof ItemCommand.ReleaseEscrow);

        saga.onWalletReply(new WalletReply.HoldReleased(UUID.randomUUID(), coins.getReservationId()));

        assertThat(status(offer)).isEqualTo(OfferStatus.CANCELLED);
        assertThat(reload(offer).getReason()).contains("not the owner");
    }

    @Test
    void declineReturnsTheProposersItemsAndNeverTouchesTheRecipient() {
        TradeOffer offer = offeredSwap();

        offerService.decline(offer.getOfferId(), "priya");
        assertThat(status(offer)).isEqualTo(OfferStatus.RELEASING);
        acknowledgeReleases(offer);

        assertThat(status(offer)).isEqualTo(OfferStatus.CANCELLED);
        assertThat(itemCommandsFor(offer)).noneMatch(c -> c instanceof ItemCommand.EscrowItem e
                && (e.itemId().equals(shield) || e.itemId().equals(helmet)));
    }

    @Test
    void recipientWhoCannotPayCancelsBothSides() {
        TradeOffer offer = propose("rahul", List.of(sword), 0, "priya", List.of(), 500);
        reserveSide(offer, OfferSide.PROPOSER);
        offerService.accept(offer.getOfferId(), "priya");
        OfferReservation priyaCoins = side(offer, OfferSide.RECIPIENT).getFirst();

        saga.onWalletReply(new WalletReply.HoldRejected(UUID.randomUUID(), priyaCoins.getReservationId(), "not enough coins"));

        assertThat(status(offer)).isEqualTo(OfferStatus.RELEASING);
        assertThat(itemCommandsFor(offer)).anyMatch(c -> c instanceof ItemCommand.ReleaseEscrow r && r.itemId().equals(sword));
        acknowledgeReleases(offer);
        assertThat(status(offer)).isEqualTo(OfferStatus.CANCELLED);
        assertThat(legs.findByOfferId(offer.getOfferId())).isEmpty();
    }

    @Test
    void onlyTheRightPlayerCanActAndAcceptIsIdempotent() {
        TradeOffer offer = offeredSwap();

        assertThatThrownBy(() -> offerService.accept(offer.getOfferId(), "rahul")).isInstanceOf(ForbiddenException.class);
        assertThatThrownBy(() -> offerService.cancel(offer.getOfferId(), "priya")).isInstanceOf(ForbiddenException.class);

        offerService.accept(offer.getOfferId(), "priya");
        offerService.accept(offer.getOfferId(), "priya");

        assertThat(itemCommandsFor(offer)).filteredOn(c -> c instanceof ItemCommand.EscrowItem e && e.itemId().equals(shield))
                .hasSize(1);
        assertThatThrownBy(() -> offerService.decline(offer.getOfferId(), "priya")).isInstanceOf(ConflictException.class);
    }

    @Test
    void invalidOffersAreRejectedUpFront() {
        assertThatThrownBy(() -> propose("rahul", List.of(sword), 0, "rahul", List.of(), 0))
                .isInstanceOf(InvalidOfferException.class);
        assertThatThrownBy(() -> propose("rahul", List.of(sword), 0, "priya", List.of(sword), 0))
                .isInstanceOf(InvalidOfferException.class);
        assertThatThrownBy(() -> propose("rahul", List.of(), 0, "priya", List.of(), 0))
                .isInstanceOf(InvalidOfferException.class);
    }

    @Test
    void acceptAndCancelRacingNeverDoBoth() throws Exception {
        List<TradeOffer> raced = new ArrayList<>();
        for (int i = 0; i < 10; i++) {
            TradeOffer offer = propose("p" + i, List.of(UUID.randomUUID()), 0, "r" + i, List.of(UUID.randomUUID()), 0);
            reserveSide(offer, OfferSide.PROPOSER);
            raced.add(offer);
        }
        try (ExecutorService pool = Executors.newVirtualThreadPerTaskExecutor()) {
            for (int i = 0; i < raced.size(); i++) {
                TradeOffer offer = raced.get(i);
                String recipient = "r" + i;
                String proposer = "p" + i;
                CountDownLatch gate = new CountDownLatch(1);
                Future<?> accept = pool.submit(() -> {
                    gate.await();
                    try {
                        offerService.accept(offer.getOfferId(), recipient);
                    } catch (ConflictException ignored) {
                    }
                    return null;
                });
                Future<?> cancel = pool.submit(() -> {
                    gate.await();
                    try {
                        offerService.cancel(offer.getOfferId(), proposer);
                    } catch (ConflictException ignored) {
                    }
                    return null;
                });
                gate.countDown();
                accept.get();
                cancel.get();
            }
        }

        for (TradeOffer offer : raced) {
            reserveSide(offer, OfferSide.RECIPIENT);
            OfferStatus s = status(offer);
            assertThat(s).isIn(OfferStatus.SWAPPING, OfferStatus.RELEASING);
            if (s == OfferStatus.RELEASING) {
                assertThat(legs.findByOfferId(offer.getOfferId())).isEmpty();
            }
        }
    }
}
