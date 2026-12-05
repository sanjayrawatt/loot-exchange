package io.github.sanjayrawatt.checkout.inventory.domain;

import jakarta.persistence.Column;
import jakarta.persistence.Embeddable;

@Embeddable
public record ReservationLine(
        @Column(name = "product_id", nullable = false, length = 64) String productId,
        @Column(nullable = false) int quantity) {
}
