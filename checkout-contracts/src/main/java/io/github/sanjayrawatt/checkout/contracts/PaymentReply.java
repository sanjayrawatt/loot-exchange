package io.github.sanjayrawatt.checkout.contracts;

import com.fasterxml.jackson.annotation.JsonSubTypes;
import com.fasterxml.jackson.annotation.JsonTypeInfo;

import java.util.UUID;

@JsonTypeInfo(use = JsonTypeInfo.Id.NAME, property = "type")
@JsonSubTypes({
        @JsonSubTypes.Type(value = PaymentReply.PaymentCharged.class, name = "PaymentCharged"),
        @JsonSubTypes.Type(value = PaymentReply.PaymentDeclined.class, name = "PaymentDeclined"),
        @JsonSubTypes.Type(value = PaymentReply.PaymentRefunded.class, name = "PaymentRefunded")
})
public sealed interface PaymentReply extends Message {

    record PaymentCharged(UUID messageId, UUID orderId, UUID paymentId) implements PaymentReply {}

    record PaymentDeclined(UUID messageId, UUID orderId, String reason) implements PaymentReply {}

    record PaymentRefunded(UUID messageId, UUID orderId) implements PaymentReply {}
}
