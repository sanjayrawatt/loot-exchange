package io.github.sanjayrawatt.loot.market.service;

import io.github.sanjayrawatt.loot.market.MarketProperties;
import io.github.sanjayrawatt.loot.market.domain.OfferReservation;
import io.github.sanjayrawatt.loot.market.domain.OfferReservationRepository;
import io.github.sanjayrawatt.loot.market.domain.OfferSide;
import io.github.sanjayrawatt.loot.market.domain.OfferStatus;
import io.github.sanjayrawatt.loot.market.domain.TradeOffer;
import io.github.sanjayrawatt.loot.market.domain.TradeOfferRepository;
import io.github.sanjayrawatt.loot.market.idempotency.IdempotencyKeyReusedException;
import io.github.sanjayrawatt.loot.market.idempotency.RequestHasher;
import io.github.sanjayrawatt.loot.market.saga.MarketRecorder;
import io.github.sanjayrawatt.loot.market.saga.OfferSaga;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionTemplate;

import java.time.Clock;
import java.time.Instant;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.UUID;

@Service
public class OfferService {

    public static final int MAX_ITEMS_PER_SIDE = 10;

    public record NewOffer(String proposerId, String recipientId, List<UUID> proposerItems, long proposerCoins,
                           List<UUID> recipientItems, long recipientCoins) {

        public NewOffer {
            proposerItems = List.copyOf(proposerItems);
            recipientItems = List.copyOf(recipientItems);
        }
    }

    private final TradeOfferRepository offers;
    private final OfferReservationRepository reservations;
    private final OfferSaga saga;
    private final MarketRecorder recorder;
    private final MarketProperties properties;
    private final TransactionTemplate tx;
    private final Clock clock;

    public OfferService(TradeOfferRepository offers, OfferReservationRepository reservations, OfferSaga saga,
                        MarketRecorder recorder, MarketProperties properties, TransactionTemplate tx, Clock clock) {
        this.offers = offers;
        this.reservations = reservations;
        this.saga = saga;
        this.recorder = recorder;
        this.properties = properties;
        this.tx = tx;
        this.clock = clock;
    }

    public Placed<TradeOffer> propose(String key, NewOffer request) {
        validate(request);
        String hash = RequestHasher.hash("offer", request.proposerId(), request.recipientId(), request.proposerItems(),
                request.proposerCoins(), request.recipientItems(), request.recipientCoins());
        var existing = offers.findByProposerIdAndIdempotencyKey(request.proposerId(), key);
        if (existing.isPresent()) {
            return replay(existing.get(), key, hash);
        }
        try {
            return new Placed<>(tx.execute(status -> create(key, hash, request)), true);
        } catch (DataIntegrityViolationException raceLost) {
            return replay(offers.findByProposerIdAndIdempotencyKey(request.proposerId(), key)
                    .orElseThrow(() -> raceLost), key, hash);
        }
    }

    @Transactional
    public TradeOffer accept(UUID offerId, String playerId) {
        TradeOffer offer = lock(offerId);
        if (!offer.getRecipientId().equals(playerId)) {
            throw new ForbiddenException("only " + offer.getRecipientId() + " can accept this offer");
        }
        Instant now = clock.instant();
        switch (offer.getStatus()) {
            case ESCROWING_RECIPIENT, SWAPPING, COMPLETED -> {
                return offer;
            }
            case OFFERED -> {
                if (offer.isExpired(now)) {
                    throw new ConflictException("offer has expired");
                }
                offer.recipientEscrowing(now, now.plus(properties.stepTimeout()));
                recorder.event(offerId, now, playerId + " accepted, reserving their side", offer.getStatus());
                saga.requestSide(offer, OfferSide.RECIPIENT, now);
                return offer;
            }
            default -> throw new ConflictException("offer is " + offer.getStatus() + " and cannot be accepted");
        }
    }

    @Transactional
    public TradeOffer decline(UUID offerId, String playerId) {
        TradeOffer offer = lock(offerId);
        if (!offer.getRecipientId().equals(playerId)) {
            throw new ForbiddenException("only " + offer.getRecipientId() + " can decline this offer");
        }
        return stop(offer, Set.of(OfferStatus.ESCROWING_PROPOSER, OfferStatus.OFFERED), "declined by " + playerId);
    }

    @Transactional
    public TradeOffer cancel(UUID offerId, String playerId) {
        TradeOffer offer = lock(offerId);
        if (!offer.getProposerId().equals(playerId)) {
            throw new ForbiddenException("only " + offer.getProposerId() + " can cancel this offer");
        }
        return stop(offer, Set.of(OfferStatus.ESCROWING_PROPOSER, OfferStatus.OFFERED, OfferStatus.ESCROWING_RECIPIENT),
                "cancelled by " + playerId);
    }

    private TradeOffer stop(TradeOffer offer, Set<OfferStatus> allowed, String reason) {
        if (offer.getStatus() == OfferStatus.RELEASING || offer.getStatus() == OfferStatus.CANCELLED) {
            return offer;
        }
        if (!allowed.contains(offer.getStatus())) {
            throw new ConflictException("offer is " + offer.getStatus() + " and cannot be stopped");
        }
        saga.startReleasing(offer, reason, clock.instant());
        return offer;
    }

    private TradeOffer create(String key, String hash, NewOffer request) {
        Instant now = clock.instant();
        TradeOffer offer = offers.saveAndFlush(TradeOffer.propose(request.proposerId(), request.recipientId(),
                request.proposerCoins(), request.recipientCoins(), key, hash, now, now.plus(properties.stepTimeout()),
                now.plus(properties.offerTtl())));
        UUID id = offer.getOfferId();
        request.proposerItems().forEach(item -> reservations.save(OfferReservation.item(id, OfferSide.PROPOSER, item)));
        request.recipientItems().forEach(item -> reservations.save(OfferReservation.item(id, OfferSide.RECIPIENT, item)));
        if (request.proposerCoins() > 0) {
            reservations.save(OfferReservation.coins(id, OfferSide.PROPOSER, request.proposerCoins()));
        }
        if (request.recipientCoins() > 0) {
            reservations.save(OfferReservation.coins(id, OfferSide.RECIPIENT, request.recipientCoins()));
        }
        recorder.event(id, now, request.proposerId() + " proposed a trade to " + request.recipientId()
                + ", reserving their side", offer.getStatus());
        saga.requestSide(offer, OfferSide.PROPOSER, now);
        return offer;
    }

    private static void validate(NewOffer r) {
        if (r.proposerId().equals(r.recipientId())) {
            throw new InvalidOfferException("cannot trade with yourself");
        }
        if (r.proposerItems().size() > MAX_ITEMS_PER_SIDE || r.recipientItems().size() > MAX_ITEMS_PER_SIDE) {
            throw new InvalidOfferException("at most " + MAX_ITEMS_PER_SIDE + " items per side");
        }
        Set<UUID> all = new HashSet<>(r.proposerItems());
        all.addAll(r.recipientItems());
        if (all.size() != r.proposerItems().size() + r.recipientItems().size()) {
            throw new InvalidOfferException("an item may appear only once in an offer");
        }
        boolean proposerGives = !r.proposerItems().isEmpty() || r.proposerCoins() > 0;
        boolean recipientGives = !r.recipientItems().isEmpty() || r.recipientCoins() > 0;
        if (!proposerGives && !recipientGives) {
            throw new InvalidOfferException("an offer must move at least one item or some coins");
        }
    }

    private TradeOffer lock(UUID offerId) {
        return offers.lockById(offerId).orElseThrow(() -> new NotFoundException("offer " + offerId));
    }

    private static Placed<TradeOffer> replay(TradeOffer existing, String key, String hash) {
        if (!existing.getRequestHash().equals(hash)) {
            throw new IdempotencyKeyReusedException(key);
        }
        return new Placed<>(existing, false);
    }
}
