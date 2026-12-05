package io.github.sanjayrawatt.loot.contracts;

import java.util.UUID;

public interface Message {

    UUID messageId();

    UUID orderId();
}
