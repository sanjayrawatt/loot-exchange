package io.github.sanjayrawatt.checkout.contracts;

import com.fasterxml.jackson.annotation.JsonSubTypes;
import com.fasterxml.jackson.annotation.JsonTypeInfo;

import java.util.UUID;

@JsonTypeInfo(use = JsonTypeInfo.Id.NAME, property = "type")
@JsonSubTypes({
        @JsonSubTypes.Type(value = InventoryReply.StockReserved.class, name = "StockReserved"),
        @JsonSubTypes.Type(value = InventoryReply.StockRejected.class, name = "StockRejected"),
        @JsonSubTypes.Type(value = InventoryReply.StockReleased.class, name = "StockReleased")
})
public sealed interface InventoryReply extends Message {

    record StockReserved(UUID messageId, UUID orderId) implements InventoryReply {}

    record StockRejected(UUID messageId, UUID orderId, String reason) implements InventoryReply {}

    record StockReleased(UUID messageId, UUID orderId) implements InventoryReply {}
}
