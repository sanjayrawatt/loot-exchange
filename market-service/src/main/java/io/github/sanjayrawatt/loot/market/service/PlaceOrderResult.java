package io.github.sanjayrawatt.loot.market.service;

import io.github.sanjayrawatt.loot.market.domain.Order;

public record PlaceOrderResult(Order order, boolean created) {}
