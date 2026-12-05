package io.github.sanjayrawatt.checkout.contracts;

import com.fasterxml.jackson.annotation.JsonSubTypes;
import com.fasterxml.jackson.annotation.JsonTypeInfo;

import java.util.List;
import java.util.UUID;

@JsonTypeInfo(use = JsonTypeInfo.Id.NAME, property = "type")
@JsonSubTypes({
        @JsonSubTypes.Type(value = InventoryCommand.ReserveStock.class, name = "ReserveStock"),
        @JsonSubTypes.Type(value = InventoryCommand.ReleaseStock.class, name = "ReleaseStock")
})
public sealed interface InventoryCommand extends Message {

    record ReserveStock(UUID messageId, UUID orderId, List<Line> lines) implements InventoryCommand {
        public ReserveStock {
            lines = List.copyOf(lines);
        }
    }

    record ReleaseStock(UUID messageId, UUID orderId) implements InventoryCommand {}

    record Line(String productId, int quantity) {}
}
