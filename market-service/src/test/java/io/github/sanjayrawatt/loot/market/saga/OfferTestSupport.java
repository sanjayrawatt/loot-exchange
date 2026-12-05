package io.github.sanjayrawatt.loot.market.saga;

import io.github.sanjayrawatt.loot.contracts.ItemCommand;
import io.github.sanjayrawatt.loot.contracts.ItemReply;
import io.github.sanjayrawatt.loot.contracts.WalletCommand;
import io.github.sanjayrawatt.loot.contracts.WalletReply;
import io.github.sanjayrawatt.loot.market.domain.OfferLeg;
import io.github.sanjayrawatt.loot.market.domain.OfferLegRepository;
import io.github.sanjayrawatt.loot.market.domain.OfferReservation;
import io.github.sanjayrawatt.loot.market.domain.OfferReservationRepository;
import io.github.sanjayrawatt.loot.market.domain.OfferSide;
import io.github.sanjayrawatt.loot.market.domain.OfferStatus;
import io.github.sanjayrawatt.loot.market.domain.TradeOffer;
import io.github.sanjayrawatt.loot.market.domain.TradeOfferRepository;
import io.github.sanjayrawatt.loot.market.service.OfferService;
import io.github.sanjayrawatt.loot.market.service.OfferService.NewOffer;
import io.github.sanjayrawatt.loot.messaging.OutboxRepository;
import org.springframework.beans.factory.annotation.Autowired;
import tools.jackson.databind.json.JsonMapper;

import java.util.List;
import java.util.UUID;

abstract class OfferTestSupport {

    @Autowired
    protected OfferService offerService;

    @Autowired
    protected MarketSagaService saga;

    @Autowired
    protected TradeOfferRepository offers;

    @Autowired
    protected OfferReservationRepository reservations;

    @Autowired
    protected OfferLegRepository legs;

    @Autowired
    protected OutboxRepository outbox;

    @Autowired
    protected JsonMapper json;

    protected TradeOffer propose(String proposer, List<UUID> give, long giveCoins, String recipient, List<UUID> want,
                                 long wantCoins) {
        return offerService.propose(UUID.randomUUID().toString(),
                new NewOffer(proposer, recipient, give, giveCoins, want, wantCoins)).value();
    }

    protected OfferStatus status(TradeOffer offer) {
        return offers.findById(offer.getOfferId()).orElseThrow().getStatus();
    }

    protected TradeOffer reload(TradeOffer offer) {
        return offers.findById(offer.getOfferId()).orElseThrow();
    }

    protected List<OfferReservation> side(TradeOffer offer, OfferSide side) {
        return reservations.findByOfferId(offer.getOfferId()).stream().filter(r -> r.getSide() == side).toList();
    }

    protected void reserveSide(TradeOffer offer, OfferSide side) {
        for (OfferReservation r : side(offer, side)) {
            if (r.isItem()) {
                saga.onItemReply(new ItemReply.ItemEscrowed(UUID.randomUUID(), offer.getOfferId(), r.getItemId(), "t"));
            } else {
                saga.onWalletReply(new WalletReply.FundsHeld(UUID.randomUUID(), r.getReservationId()));
            }
        }
    }

    protected void acknowledgeReleases(TradeOffer offer) {
        for (OfferReservation r : reservations.findByOfferId(offer.getOfferId())) {
            if (r.isItem()) {
                saga.onItemReply(new ItemReply.EscrowReleased(UUID.randomUUID(), offer.getOfferId(), r.getItemId()));
            } else {
                saga.onWalletReply(new WalletReply.HoldReleased(UUID.randomUUID(), r.getReservationId()));
            }
        }
    }

    protected void deliverAllLegs(TradeOffer offer) {
        for (OfferLeg leg : legs.findByOfferId(offer.getOfferId())) {
            if (leg.isItem()) {
                saga.onItemReply(new ItemReply.ItemTransferred(UUID.randomUUID(), leg.getLegId()));
            } else {
                saga.onWalletReply(new WalletReply.HoldCaptured(UUID.randomUUID(), leg.getLegId()));
            }
        }
    }

    protected List<ItemCommand> itemCommandsFor(TradeOffer offer) {
        return outbox.findAll().stream()
                .filter(m -> m.getTopic().equals("item.commands"))
                .map(m -> json.readValue(m.getPayload(), ItemCommand.class))
                .filter(c -> c.sagaId().equals(offer.getOfferId()) || legs.existsById(c.sagaId())
                        && legs.findById(c.sagaId()).orElseThrow().getOfferId().equals(offer.getOfferId()))
                .toList();
    }

    protected List<WalletCommand> walletCommandsFor(TradeOffer offer) {
        List<UUID> ids = reservations.findByOfferId(offer.getOfferId()).stream()
                .map(OfferReservation::getReservationId).toList();
        List<UUID> legIds = legs.findByOfferId(offer.getOfferId()).stream().map(OfferLeg::getLegId).toList();
        return outbox.findAll().stream()
                .filter(m -> m.getTopic().equals("wallet.commands"))
                .map(m -> json.readValue(m.getPayload(), WalletCommand.class))
                .filter(c -> ids.contains(c.sagaId()) || legIds.contains(c.sagaId()))
                .toList();
    }
}
