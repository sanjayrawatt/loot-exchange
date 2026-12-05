package io.github.sanjayrawatt.checkout.contracts;

import com.fasterxml.jackson.annotation.JsonSubTypes;
import com.fasterxml.jackson.annotation.JsonTypeInfo;

import java.util.UUID;

@JsonTypeInfo(use = JsonTypeInfo.Id.NAME, property = "type")
@JsonSubTypes({
        @JsonSubTypes.Type(value = PaymentCommand.ChargePayment.class, name = "ChargePayment"),
        @JsonSubTypes.Type(value = PaymentCommand.RefundPayment.class, name = "RefundPayment")
})
public sealed interface PaymentCommand extends Message {

    record ChargePayment(UUID messageId, UUID orderId, String customerId, long amountPaise) implements PaymentCommand {}

    record RefundPayment(UUID messageId, UUID orderId) implements PaymentCommand {}
}
