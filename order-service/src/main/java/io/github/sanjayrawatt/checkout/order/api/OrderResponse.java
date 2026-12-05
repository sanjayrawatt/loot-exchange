package io.github.sanjayrawatt.checkout.order.api;

import io.github.sanjayrawatt.checkout.order.domain.Order;
import io.github.sanjayrawatt.checkout.order.domain.OrderStatus;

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
