package io.github.sanjayrawatt.loot.contracts;

import com.fasterxml.jackson.annotation.JsonSubTypes;
import com.fasterxml.jackson.annotation.JsonTypeInfo;

import java.util.UUID;

@JsonTypeInfo(use = JsonTypeInfo.Id.NAME, property = "type")
@JsonSubTypes({
        @JsonSubTypes.Type(value = ItemReply.ItemEscrowed.class, name = "ItemEscrowed"),
        @JsonSubTypes.Type(value = ItemReply.EscrowRejected.class, name = "EscrowRejected"),
        @JsonSubTypes.Type(value = ItemReply.EscrowReleased.class, name = "EscrowReleased"),
        @JsonSubTypes.Type(value = ItemReply.ItemTransferred.class, name = "ItemTransferred"),
        @JsonSubTypes.Type(value = ItemReply.TransferRejected.class, name = "TransferRejected")
})
public sealed interface ItemReply extends Message {

    record ItemEscrowed(UUID messageId, UUID sagaId, UUID itemId, String itemType) implements ItemReply {}

    record EscrowRejected(UUID messageId, UUID sagaId, UUID itemId, String reason) implements ItemReply {}

    record EscrowReleased(UUID messageId, UUID sagaId, UUID itemId) implements ItemReply {}

    record ItemTransferred(UUID messageId, UUID sagaId) implements ItemReply {}

    record TransferRejected(UUID messageId, UUID sagaId, String reason) implements ItemReply {}
}
