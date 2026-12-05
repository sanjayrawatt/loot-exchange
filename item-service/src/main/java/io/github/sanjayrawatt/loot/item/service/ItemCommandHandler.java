package io.github.sanjayrawatt.loot.item.service;

import io.github.sanjayrawatt.loot.contracts.ItemCommand;
import io.github.sanjayrawatt.loot.contracts.ItemCommand.EscrowItem;
import io.github.sanjayrawatt.loot.contracts.ItemCommand.ReleaseEscrow;
import io.github.sanjayrawatt.loot.contracts.ItemCommand.TransferItem;
import io.github.sanjayrawatt.loot.contracts.ItemReply;
import io.github.sanjayrawatt.loot.contracts.ItemReply.EscrowRejected;
import io.github.sanjayrawatt.loot.contracts.ItemReply.EscrowReleased;
import io.github.sanjayrawatt.loot.contracts.ItemReply.ItemEscrowed;
import io.github.sanjayrawatt.loot.contracts.ItemReply.ItemTransferred;
import io.github.sanjayrawatt.loot.contracts.ItemReply.TransferRejected;
import io.github.sanjayrawatt.loot.contracts.Topics;
import io.github.sanjayrawatt.loot.item.domain.EscrowTombstoneRepository;
import io.github.sanjayrawatt.loot.item.domain.Item;
import io.github.sanjayrawatt.loot.item.domain.ItemRepository;
import io.github.sanjayrawatt.loot.item.domain.ItemState;
import io.github.sanjayrawatt.loot.item.domain.ItemTransfer;
import io.github.sanjayrawatt.loot.item.domain.ItemTransferRepository;
import io.github.sanjayrawatt.loot.messaging.Inbox;
import io.github.sanjayrawatt.loot.messaging.Outbox;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Clock;
import java.util.Optional;
import java.util.UUID;

@Service
public class ItemCommandHandler {

    private final Inbox inbox;
    private final Outbox outbox;
    private final ItemRepository items;
    private final ItemTransferRepository transfers;
    private final EscrowTombstoneRepository tombstones;
    private final Clock clock;

    public ItemCommandHandler(Inbox inbox, Outbox outbox, ItemRepository items, ItemTransferRepository transfers,
                              EscrowTombstoneRepository tombstones, Clock clock) {
        this.inbox = inbox;
        this.outbox = outbox;
        this.items = items;
        this.transfers = transfers;
        this.tombstones = tombstones;
        this.clock = clock;
    }

    @Transactional
    public void handle(ItemCommand command) {
        if (!inbox.firstDelivery(command.messageId())) {
            return;
        }
        ItemReply reply = switch (command) {
            case EscrowItem escrow -> escrow(escrow);
            case ReleaseEscrow release -> release(release);
            case TransferItem transfer -> transfer(transfer);
        };
        outbox.enqueue(Topics.ITEM_REPLIES, ItemReply.class, reply);
    }

    private ItemReply escrow(EscrowItem command) {
        UUID sagaId = command.sagaId();
        if (tombstones.existsById(sagaId)) {
            return rejectEscrow(sagaId, command.itemId(), "listing already cancelled");
        }
        Optional<Item> found = items.lockById(command.itemId());
        if (found.isEmpty()) {
            return rejectEscrow(sagaId, command.itemId(), "unknown item");
        }
        Item item = found.get();
        if (item.isEscrowedFor(sagaId)) {
            return new ItemEscrowed(UUID.randomUUID(), sagaId, item.getItemId(), item.getTypeId());
        }
        if (!item.getOwnerId().equals(command.ownerId())) {
            return rejectEscrow(sagaId, command.itemId(), "not the owner");
        }
        if (item.getState() != ItemState.OWNED) {
            return rejectEscrow(sagaId, command.itemId(), "item already listed");
        }
        item.escrow(sagaId);
        return new ItemEscrowed(UUID.randomUUID(), sagaId, item.getItemId(), item.getTypeId());
    }

    private ItemReply release(ReleaseEscrow command) {
        UUID sagaId = command.sagaId();
        Optional<Item> item = items.lockById(command.itemId());
        if (item.isPresent() && item.get().isEscrowedFor(sagaId)) {
            item.get().releaseEscrow();
        } else {
            tombstones.insertIfAbsent(sagaId, clock.instant());
        }
        return new EscrowReleased(UUID.randomUUID(), sagaId, command.itemId());
    }

    private ItemReply transfer(TransferItem command) {
        UUID tradeId = command.sagaId();
        if (transfers.existsByTradeId(tradeId)) {
            return new ItemTransferred(UUID.randomUUID(), tradeId);
        }
        Optional<Item> found = items.lockById(command.itemId());
        if (found.isEmpty()) {
            return new TransferRejected(UUID.randomUUID(), tradeId, "unknown item");
        }
        Item item = found.get();
        if (!item.isEscrowedFor(command.listingId()) || !item.getOwnerId().equals(command.fromPlayer())) {
            return new TransferRejected(UUID.randomUUID(), tradeId, "item is not in escrow for this listing");
        }
        item.transferTo(command.toPlayer());
        transfers.save(new ItemTransfer(item.getItemId(), tradeId, command.fromPlayer(), command.toPlayer(),
                clock.instant()));
        return new ItemTransferred(UUID.randomUUID(), tradeId);
    }

    private static ItemReply rejectEscrow(UUID sagaId, UUID itemId, String reason) {
        return new EscrowRejected(UUID.randomUUID(), sagaId, itemId, reason);
    }
}
