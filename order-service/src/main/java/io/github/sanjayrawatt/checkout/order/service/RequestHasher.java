package io.github.sanjayrawatt.checkout.order.service;

import io.github.sanjayrawatt.checkout.order.domain.Order;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.Comparator;
import java.util.HexFormat;
import java.util.stream.Collectors;

final class RequestHasher {

    private RequestHasher() {
    }

    static String hash(PlaceOrderCommand command) {
        String canonical = command.customerId() + "|" + command.items().stream()
                .sorted(Comparator.comparing(Order.NewItem::productId))
                .map(i -> i.productId() + ":" + i.quantity() + ":" + i.unitPricePaise())
                .collect(Collectors.joining(","));
        try {
            byte[] digest = MessageDigest.getInstance("SHA-256").digest(canonical.getBytes(StandardCharsets.UTF_8));
            return HexFormat.of().formatHex(digest);
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException("SHA-256 not available", e);
        }
    }
}
