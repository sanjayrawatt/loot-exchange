package io.github.sanjayrawatt.checkout.contracts;

import java.util.UUID;

public interface Message {

    UUID messageId();

    UUID orderId();
}
