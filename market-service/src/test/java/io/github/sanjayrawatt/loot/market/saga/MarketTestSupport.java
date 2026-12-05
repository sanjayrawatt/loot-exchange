package io.github.sanjayrawatt.loot.market.saga;

import io.github.sanjayrawatt.loot.contracts.ItemCommand;
import io.github.sanjayrawatt.loot.contracts.ItemReply;
import io.github.sanjayrawatt.loot.contracts.WalletCommand;
import io.github.sanjayrawatt.loot.contracts.WalletReply;
import io.github.sanjayrawatt.loot.market.domain.BuyOrder;
import io.github.sanjayrawatt.loot.market.domain.BuyOrderRepository;
import io.github.sanjayrawatt.loot.market.domain.Listing;
import io.github.sanjayrawatt.loot.market.domain.ListingRepository;
import io.github.sanjayrawatt.loot.market.domain.Trade;
import io.github.sanjayrawatt.loot.market.domain.TradeRepository;
import io.github.sanjayrawatt.loot.market.service.TradingService;
import io.github.sanjayrawatt.loot.messaging.OutboxMessage;
import io.github.sanjayrawatt.loot.messaging.OutboxRepository;
import org.springframework.beans.factory.annotation.Autowired;
import tools.jackson.databind.json.JsonMapper;

import java.util.Comparator;
import java.util.List;
import java.util.UUID;

abstract class MarketTestSupport {

    @Autowired
    protected TradingService trading;

    @Autowired
    protected MarketSagaService saga;

    @Autowired
    protected ListingRepository listings;

    @Autowired
    protected BuyOrderRepository buyOrders;

    @Autowired
    protected TradeRepository trades;

    @Autowired
    protected OutboxRepository outbox;

    @Autowired
    protected JsonMapper json;

    protected final String type = "type-" + UUID.randomUUID();

    protected Listing pendingListing(String seller, long price) {
        return trading.placeListing(UUID.randomUUID().toString(), seller, UUID.randomUUID(), price).value();
    }

    protected Listing openListing(String seller, long price) {
        Listing listing = pendingListing(seller, price);
        escrowed(listing);
        return reload(listing);
    }

    protected void escrowed(Listing listing) {
        saga.onItemReply(new ItemReply.ItemEscrowed(UUID.randomUUID(), listing.getListingId(), listing.getItemId(), type));
    }

    protected BuyOrder pendingBid(String buyer, long maxPrice) {
        return trading.placeBuyOrder(UUID.randomUUID().toString(), buyer, type, maxPrice).value();
    }

    protected BuyOrder openBid(String buyer, long maxPrice) {
        BuyOrder order = pendingBid(buyer, maxPrice);
        held(order);
        return reload(order);
    }

    protected void held(BuyOrder order) {
        saga.onWalletReply(new WalletReply.FundsHeld(UUID.randomUUID(), order.getBuyOrderId()));
    }

    protected Listing reload(Listing l) {
        return listings.findById(l.getListingId()).orElseThrow();
    }

    protected BuyOrder reload(BuyOrder o) {
        return buyOrders.findById(o.getBuyOrderId()).orElseThrow();
    }

    protected List<Trade> tradesOfType() {
        return trades.findAll().stream().filter(t -> t.getItemType().equals(type)).toList();
    }

    protected List<ItemCommand> itemCommands(UUID sagaId) {
        return outbox.findAll().stream()
                .filter(m -> m.getMessageKey().equals(sagaId.toString()) && m.getTopic().equals("item.commands"))
                .sorted(Comparator.comparing(OutboxMessage::getCreatedAt))
                .map(m -> json.readValue(m.getPayload(), ItemCommand.class))
                .toList();
    }

    protected List<WalletCommand> walletCommands(UUID sagaId) {
        return outbox.findAll().stream()
                .filter(m -> m.getMessageKey().equals(sagaId.toString()) && m.getTopic().equals("wallet.commands"))
                .sorted(Comparator.comparing(OutboxMessage::getCreatedAt))
                .map(m -> json.readValue(m.getPayload(), WalletCommand.class))
                .toList();
    }
}
