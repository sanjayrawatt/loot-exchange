package io.github.sanjayrawatt.loot.market.domain;

public enum BuyOrderStatus {
    PENDING_HOLD,
    OPEN,
    MATCHED,
    FILLED,
    CANCELLING,
    CANCELLED,
    REJECTED
}
