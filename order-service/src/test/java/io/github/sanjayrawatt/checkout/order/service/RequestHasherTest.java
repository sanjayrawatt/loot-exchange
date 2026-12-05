package io.github.sanjayrawatt.checkout.order.service;

import io.github.sanjayrawatt.checkout.order.domain.Order.NewItem;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

class RequestHasherTest {

    @Test
    void itemOrderDoesNotChangeHash() {
        var a = new PlaceOrderCommand("k", "c1", List.of(new NewItem("p1", 1, 100), new NewItem("p2", 2, 50)));
        var b = new PlaceOrderCommand("k", "c1", List.of(new NewItem("p2", 2, 50), new NewItem("p1", 1, 100)));

        assertThat(RequestHasher.hash(a)).isEqualTo(RequestHasher.hash(b)).hasSize(64);
    }

    @Test
    void differentQuantityChangesHash() {
        var a = new PlaceOrderCommand("k", "c1", List.of(new NewItem("p1", 1, 100)));
        var b = new PlaceOrderCommand("k", "c1", List.of(new NewItem("p1", 2, 100)));

        assertThat(RequestHasher.hash(a)).isNotEqualTo(RequestHasher.hash(b));
    }

    @Test
    void differentCustomerChangesHash() {
        var a = new PlaceOrderCommand("k", "c1", List.of(new NewItem("p1", 1, 100)));
        var b = new PlaceOrderCommand("k", "c2", List.of(new NewItem("p1", 1, 100)));

        assertThat(RequestHasher.hash(a)).isNotEqualTo(RequestHasher.hash(b));
    }
}
