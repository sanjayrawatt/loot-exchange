package io.github.sanjayrawatt.checkout.order.service;

import io.github.sanjayrawatt.checkout.order.domain.Order;

public record PlaceOrderResult(Order order, boolean created) {}
