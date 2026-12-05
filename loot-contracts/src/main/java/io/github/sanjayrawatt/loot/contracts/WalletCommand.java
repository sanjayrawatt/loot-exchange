package io.github.sanjayrawatt.loot.contracts;

import com.fasterxml.jackson.annotation.JsonSubTypes;
import com.fasterxml.jackson.annotation.JsonTypeInfo;

import java.util.UUID;

@JsonTypeInfo(use = JsonTypeInfo.Id.NAME, property = "type")
@JsonSubTypes({
        @JsonSubTypes.Type(value = WalletCommand.HoldFunds.class, name = "HoldFunds"),
        @JsonSubTypes.Type(value = WalletCommand.ReleaseHold.class, name = "ReleaseHold"),
        @JsonSubTypes.Type(value = WalletCommand.CaptureHold.class, name = "CaptureHold")
})
public sealed interface WalletCommand extends Message {

    record HoldFunds(UUID messageId, UUID sagaId, String playerId, long amount) implements WalletCommand {}

    record ReleaseHold(UUID messageId, UUID sagaId) implements WalletCommand {}

    record CaptureHold(UUID messageId, UUID sagaId, UUID holdId, String sellerId, long price, long fee)
            implements WalletCommand {}
}
