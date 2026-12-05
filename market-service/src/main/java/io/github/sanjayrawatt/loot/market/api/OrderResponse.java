package io.github.sanjayrawatt.loot.market.api;

import io.github.sanjayrawatt.loot.market.domain.Order;
import io.github.sanjayrawatt.loot.market.domain.OrderStatus;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

public record OrderResponse(
        UUID id,
        String customerId,
        OrderStatus status,
        long totalPaise,
        String cancelReason,
        List<Item> items,
        Instant createdAt,
        Instant updatedAt) {

    public record Item(String productId, int quantity, long unitPricePaise) {}

    static OrderResponse from(Order order) {
        List<Item> items = order.getItems().stream()
                .map(i -> new Item(i.getProductId(), i.getQuantity(), i.getUnitPricePaise()))
                .toList();
        return new OrderResponse(order.getId(), order.getCustomerId(), order.getStatus(),
                order.getTotalPaise(), order.getCancelReason(), items, order.getCreatedAt(), order.getUpdatedAt());
    }
}
