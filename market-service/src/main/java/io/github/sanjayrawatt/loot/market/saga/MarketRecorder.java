package io.github.sanjayrawatt.loot.market.saga;

import io.github.sanjayrawatt.loot.contracts.ItemCommand;
import io.github.sanjayrawatt.loot.contracts.Topics;
import io.github.sanjayrawatt.loot.contracts.WalletCommand;
import io.github.sanjayrawatt.loot.market.domain.MarketEvent;
import io.github.sanjayrawatt.loot.market.domain.MarketEventRepository;
import io.github.sanjayrawatt.loot.market.domain.Trade;
import io.github.sanjayrawatt.loot.messaging.Outbox;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;
import java.util.UUID;

@Component
@Transactional(propagation = Propagation.MANDATORY)
public class MarketRecorder {

    private final Outbox outbox;
    private final MarketEventRepository events;

    public MarketRecorder(Outbox outbox, MarketEventRepository events) {
        this.outbox = outbox;
        this.events = events;
    }

    public void event(UUID subjectId, Instant at, String description, Enum<?> statusAfter) {
        events.save(new MarketEvent(subjectId, at, description, statusAfter));
    }

    public void send(ItemCommand command) {
        outbox.enqueue(Topics.ITEM_COMMANDS, ItemCommand.class, command);
    }

    public void send(WalletCommand command) {
        outbox.enqueue(Topics.WALLET_COMMANDS, WalletCommand.class, command);
    }

    public void sendTransfer(Trade trade) {
        send(new ItemCommand.TransferItem(UUID.randomUUID(), trade.getTradeId(), trade.getListingId(),
                trade.getItemId(), trade.getSellerId(), trade.getBuyerId()));
    }

    public void sendCapture(Trade trade) {
        send(new WalletCommand.CaptureHold(UUID.randomUUID(), trade.getTradeId(), trade.getBuyOrderId(),
                trade.getSellerId(), trade.getPrice(), trade.getFee()));
    }
}
