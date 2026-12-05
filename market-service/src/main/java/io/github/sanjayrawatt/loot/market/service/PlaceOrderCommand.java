package io.github.sanjayrawatt.loot.market.service;

import io.github.sanjayrawatt.loot.market.domain.Order;

import java.util.List;

public record PlaceOrderCommand(String idempotencyKey, String customerId, List<Order.NewItem> items) {

    public PlaceOrderCommand {
        items = List.copyOf(items);
    }
}
