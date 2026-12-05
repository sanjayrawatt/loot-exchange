package io.github.sanjayrawatt.loot.market.saga;

import io.github.sanjayrawatt.loot.contracts.ItemCommand;
import io.github.sanjayrawatt.loot.contracts.WalletCommand;
import io.github.sanjayrawatt.loot.market.MarketProperties;
import io.github.sanjayrawatt.loot.market.domain.OfferLeg;
import io.github.sanjayrawatt.loot.market.domain.OfferLegRepository;
import io.github.sanjayrawatt.loot.market.domain.OfferReservation;
import io.github.sanjayrawatt.loot.market.domain.OfferReservationRepository;
import io.github.sanjayrawatt.loot.market.domain.OfferSide;
import io.github.sanjayrawatt.loot.market.domain.OfferStatus;
import io.github.sanjayrawatt.loot.market.domain.ReservationStatus;
import io.github.sanjayrawatt.loot.market.domain.TradeOffer;
import io.github.sanjayrawatt.loot.market.domain.TradeOfferRepository;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import java.util.function.BiConsumer;

@Component
@Transactional(propagation = Propagation.MANDATORY)
public class OfferSaga {

    private static final Logger log = LoggerFactory.getLogger(OfferSaga.class);
    private static final int DEADLINE_BATCH = 100;

    private final TradeOfferRepository offers;
    private final OfferReservationRepository reservations;
    private final OfferLegRepository legs;
    private final MarketRecorder recorder;
    private final MarketProperties properties;

    public OfferSaga(TradeOfferRepository offers, OfferReservationRepository reservations, OfferLegRepository legs,
                     MarketRecorder recorder, MarketProperties properties) {
        this.offers = offers;
        this.reservations = reservations;
        this.legs = legs;
        this.recorder = recorder;
        this.properties = properties;
    }

    public void requestSide(TradeOffer offer, OfferSide side, Instant now) {
        List<OfferReservation> sideReservations = reservations.findByOfferId(offer.getOfferId()).stream()
                .filter(r -> r.getSide() == side)
                .toList();
        if (sideReservations.isEmpty()) {
            sideReady(offer, side, now);
            return;
        }
        String player = offer.playerOn(side);
        for (OfferReservation r : sideReservations) {
            r.requested();
            if (r.isItem()) {
                recorder.send(new ItemCommand.EscrowItem(UUID.randomUUID(), offer.getOfferId(), r.getItemId(), player));
            } else {
                recorder.send(new WalletCommand.HoldFunds(UUID.randomUUID(), r.getReservationId(), player, r.getCoins()));
            }
        }
    }

    public boolean onItemReserved(UUID offerId, UUID itemId, Instant now) {
        return withReservation(offerId, reservations.findByOfferIdAndItemId(offerId, itemId),
                (offer, r) -> reserved(offer, r, now));
    }

    public boolean onItemRejected(UUID offerId, UUID itemId, String reason, Instant now) {
        return withReservation(offerId, reservations.findByOfferIdAndItemId(offerId, itemId),
                (offer, r) -> rejected(offer, r, reason, now));
    }

    public boolean onItemReleased(UUID offerId, UUID itemId, Instant now) {
        return withReservation(offerId, reservations.findByOfferIdAndItemId(offerId, itemId),
                (offer, r) -> released(offer, r, now));
    }

    public boolean onCoinsReserved(UUID holdId, Instant now) {
        return withHold(holdId, (offer, r) -> reserved(offer, r, now));
    }

    public boolean onCoinsRejected(UUID holdId, String reason, Instant now) {
        return withHold(holdId, (offer, r) -> rejected(offer, r, reason, now));
    }

    public boolean onCoinsReleased(UUID holdId, Instant now) {
        return withHold(holdId, (offer, r) -> released(offer, r, now));
    }

    public boolean onLegDone(UUID legId, Instant now) {
        Optional<OfferLeg> leg = legs.findById(legId);
        if (leg.isEmpty()) {
            return false;
        }
        TradeOffer offer = offers.lockById(leg.get().getOfferId()).orElseThrow();
        OfferLeg locked = legs.findById(legId).orElseThrow();
        if (offer.getStatus() == OfferStatus.SWAPPING && locked.markDone()) {
            if (legs.findByOfferId(offer.getOfferId()).stream().allMatch(OfferLeg::isDone)) {
                offer.completed(now);
                recorder.event(offer.getOfferId(), now, "every item and coin delivered, trade complete", offer.getStatus());
            }
        }
        return true;
    }

    public boolean onLegFailed(UUID legId, String reason, Instant now) {
        Optional<OfferLeg> leg = legs.findById(legId);
        if (leg.isEmpty()) {
            return false;
        }
        TradeOffer offer = offers.lockById(leg.get().getOfferId()).orElseThrow();
        if (offer.getStatus() == OfferStatus.SWAPPING) {
            offer.failed(reason, now);
            log.error("offer {} failed and needs manual review: {}", offer.getOfferId(), reason);
            recorder.event(offer.getOfferId(), now, "FAILED, needs manual review: " + reason, offer.getStatus());
        }
        return true;
    }

    public void startReleasing(TradeOffer offer, String reason, Instant now) {
        offer.releasing(reason, now, now.plus(properties.retryDelay(0)));
        recorder.event(offer.getOfferId(), now, reason + ", releasing everything that was reserved", offer.getStatus());
        sendReleases(offer);
        finishReleasingIfDone(offer, now);
    }

    public int processDeadlines(Instant now) {
        List<UUID> due = offers.lockDueIds(now, DEADLINE_BATCH);
        for (UUID id : due) {
            TradeOffer offer = offers.lockById(id).orElseThrow();
            switch (offer.getStatus()) {
                case ESCROWING_PROPOSER -> startReleasing(offer, "timed out reserving the proposer's side", now);
                case ESCROWING_RECIPIENT -> startReleasing(offer, "timed out reserving the recipient's side", now);
                case OFFERED -> startReleasing(offer, "offer expired", now);
                case RELEASING -> {
                    offer.retryLater(now.plus(properties.retryDelay(offer.getAttempts() + 1)));
                    sendReleases(offer);
                    recorder.event(id, now, "release not acknowledged yet, sending again", offer.getStatus());
                }
                case SWAPPING -> {
                    offer.retryLater(now.plus(properties.retryDelay(offer.getAttempts() + 1)));
                    legs.findByOfferId(id).stream().filter(l -> !l.isDone()).forEach(l -> sendLeg(offer, l));
                    recorder.event(id, now, "delivery not acknowledged yet, sending again", offer.getStatus());
                }
                default -> {
                }
            }
        }
        return due.size();
    }

    private void reserved(TradeOffer offer, OfferReservation r, Instant now) {
        if (!r.reserved()) {
            return;
        }
        if (offer.getStatus() == OfferStatus.ESCROWING_PROPOSER && sideReserved(offer, OfferSide.PROPOSER)) {
            sideReady(offer, OfferSide.PROPOSER, now);
        } else if (offer.getStatus() == OfferStatus.ESCROWING_RECIPIENT && sideReserved(offer, OfferSide.RECIPIENT)) {
            sideReady(offer, OfferSide.RECIPIENT, now);
        }
    }

    private void rejected(TradeOffer offer, OfferReservation r, String reason, Instant now) {
        r.rejected(reason);
        switch (offer.getStatus()) {
            case ESCROWING_PROPOSER -> startReleasing(offer, "proposer's side could not be reserved: " + reason, now);
            case ESCROWING_RECIPIENT -> startReleasing(offer, "recipient's side could not be reserved: " + reason, now);
            case RELEASING -> finishReleasingIfDone(offer, now);
            default -> {
            }
        }
    }

    private void released(TradeOffer offer, OfferReservation r, Instant now) {
        r.markReleased();
        if (offer.getStatus() == OfferStatus.RELEASING) {
            finishReleasingIfDone(offer, now);
        }
    }

    private void sideReady(TradeOffer offer, OfferSide side, Instant now) {
        if (side == OfferSide.PROPOSER) {
            offer.offered(now);
            recorder.event(offer.getOfferId(), now, "proposer's side reserved, waiting for " + offer.getRecipientId(),
                    offer.getStatus());
        } else {
            beginSwap(offer, now);
        }
    }

    private void beginSwap(TradeOffer offer, Instant now) {
        offer.swapping(now, now.plus(properties.stepTimeout()));
        for (OfferReservation r : reservations.findByOfferId(offer.getOfferId())) {
            String from = offer.playerOn(r.getSide());
            String to = offer.playerOn(r.getSide() == OfferSide.PROPOSER ? OfferSide.RECIPIENT : OfferSide.PROPOSER);
            OfferLeg leg = r.isItem()
                    ? OfferLeg.item(offer.getOfferId(), r.getItemId(), from, to)
                    : OfferLeg.coins(offer.getOfferId(), r.getReservationId(), r.getCoins(), from, to);
            legs.save(leg);
            sendLeg(offer, leg);
        }
        recorder.event(offer.getOfferId(), now, "both sides reserved, swapping", offer.getStatus());
        if (legs.findByOfferId(offer.getOfferId()).isEmpty()) {
            offer.completed(now);
        }
    }

    private void sendLeg(TradeOffer offer, OfferLeg leg) {
        if (leg.isItem()) {
            recorder.send(new ItemCommand.TransferItem(UUID.randomUUID(), leg.getLegId(), offer.getOfferId(),
                    leg.getItemId(), leg.getFromPlayer(), leg.getToPlayer()));
        } else {
            recorder.send(new WalletCommand.CaptureHold(UUID.randomUUID(), leg.getLegId(), leg.getHoldId(),
                    leg.getToPlayer(), leg.getCoins(), 0));
        }
    }

    private void sendReleases(TradeOffer offer) {
        for (OfferReservation r : reservations.findByOfferId(offer.getOfferId())) {
            if (!r.needsRelease()) {
                continue;
            }
            if (r.isItem()) {
                recorder.send(new ItemCommand.ReleaseEscrow(UUID.randomUUID(), offer.getOfferId(), r.getItemId()));
            } else {
                recorder.send(new WalletCommand.ReleaseHold(UUID.randomUUID(), r.getReservationId()));
            }
        }
    }

    private void finishReleasingIfDone(TradeOffer offer, Instant now) {
        if (reservations.findByOfferId(offer.getOfferId()).stream().allMatch(OfferReservation::isSettledForCancel)) {
            offer.cancelled(now);
            recorder.event(offer.getOfferId(), now, "everything returned to its owner", offer.getStatus());
        }
    }

    private boolean sideReserved(TradeOffer offer, OfferSide side) {
        return reservations.findByOfferId(offer.getOfferId()).stream()
                .filter(r -> r.getSide() == side)
                .allMatch(r -> r.getStatus() == ReservationStatus.RESERVED);
    }

    private boolean withReservation(UUID offerId, Optional<OfferReservation> reservation,
                                    BiConsumer<TradeOffer, OfferReservation> action) {
        if (reservation.isEmpty()) {
            return false;
        }
        TradeOffer offer = offers.lockById(offerId).orElseThrow();
        action.accept(offer, reservations.findById(reservation.get().getReservationId()).orElseThrow());
        return true;
    }

    private boolean withHold(UUID holdId, BiConsumer<TradeOffer, OfferReservation> action) {
        Optional<OfferReservation> r = reservations.findById(holdId);
        return r.isPresent() && withReservation(r.get().getOfferId(), r, action);
    }
}
