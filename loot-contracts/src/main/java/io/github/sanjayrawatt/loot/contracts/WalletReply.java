package io.github.sanjayrawatt.loot.contracts;

import com.fasterxml.jackson.annotation.JsonSubTypes;
import com.fasterxml.jackson.annotation.JsonTypeInfo;

import java.util.UUID;

@JsonTypeInfo(use = JsonTypeInfo.Id.NAME, property = "type")
@JsonSubTypes({
        @JsonSubTypes.Type(value = WalletReply.FundsHeld.class, name = "FundsHeld"),
        @JsonSubTypes.Type(value = WalletReply.HoldRejected.class, name = "HoldRejected"),
        @JsonSubTypes.Type(value = WalletReply.HoldReleased.class, name = "HoldReleased"),
        @JsonSubTypes.Type(value = WalletReply.HoldCaptured.class, name = "HoldCaptured"),
        @JsonSubTypes.Type(value = WalletReply.CaptureRejected.class, name = "CaptureRejected")
})
public sealed interface WalletReply extends Message {

    record FundsHeld(UUID messageId, UUID sagaId) implements WalletReply {}

    record HoldRejected(UUID messageId, UUID sagaId, String reason) implements WalletReply {}

    record HoldReleased(UUID messageId, UUID sagaId) implements WalletReply {}

    record HoldCaptured(UUID messageId, UUID sagaId) implements WalletReply {}

    record CaptureRejected(UUID messageId, UUID sagaId, String reason) implements WalletReply {}
}
