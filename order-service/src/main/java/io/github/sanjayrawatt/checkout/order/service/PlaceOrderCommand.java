package io.github.sanjayrawatt.checkout.order.service;

import io.github.sanjayrawatt.checkout.order.domain.Order;

import java.util.List;

public record PlaceOrderCommand(String idempotencyKey, String customerId, List<Order.NewItem> items) {

    public PlaceOrderCommand {
        items = List.copyOf(items);
    }
}
