package io.github.sanjayrawatt.loot.contracts;

import com.fasterxml.jackson.annotation.JsonSubTypes;
import com.fasterxml.jackson.annotation.JsonTypeInfo;

import java.util.UUID;

@JsonTypeInfo(use = JsonTypeInfo.Id.NAME, property = "type")
@JsonSubTypes({
        @JsonSubTypes.Type(value = ItemCommand.EscrowItem.class, name = "EscrowItem"),
        @JsonSubTypes.Type(value = ItemCommand.ReleaseEscrow.class, name = "ReleaseEscrow"),
        @JsonSubTypes.Type(value = ItemCommand.TransferItem.class, name = "TransferItem")
})
public sealed interface ItemCommand extends Message {

    record EscrowItem(UUID messageId, UUID sagaId, UUID itemId, String ownerId) implements ItemCommand {}

    record ReleaseEscrow(UUID messageId, UUID sagaId, UUID itemId) implements ItemCommand {}

    record TransferItem(UUID messageId, UUID sagaId, UUID listingId, UUID itemId, String fromPlayer,
                        String toPlayer) implements ItemCommand {}
}
