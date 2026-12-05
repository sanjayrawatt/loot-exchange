package io.github.sanjayrawatt.checkout.order.api;

import io.github.sanjayrawatt.checkout.order.domain.Order;
import io.github.sanjayrawatt.checkout.order.domain.Order.NewItem;
import io.github.sanjayrawatt.checkout.order.service.IdempotencyKeyReusedException;
import io.github.sanjayrawatt.checkout.order.service.OrderNotFoundException;
import io.github.sanjayrawatt.checkout.order.service.OrderService;
import io.github.sanjayrawatt.checkout.order.service.PlaceOrderResult;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.webmvc.test.autoconfigure.WebMvcTest;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.assertj.MockMvcTester;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

@WebMvcTest(OrderController.class)
class OrderControllerTest {

    private static final String VALID_BODY = """
            {"customerId":"c1","items":[{"productId":"p1","quantity":2,"unitPricePaise":250}]}
            """;

    @Autowired
    private MockMvcTester mvc;

    @MockitoBean
    private OrderService orderService;

    private Order sampleOrder() {
        return Order.place("c1", "k1", "h".repeat(64), List.of(new NewItem("p1", 2, 250)),
                Instant.parse("2026-12-05T10:00:00Z"));
    }

    @Test
    void createdOrderReturns201WithLocation() {
        Order order = sampleOrder();
        when(orderService.placeOrder(any())).thenReturn(new PlaceOrderResult(order, true));

        assertThat(mvc.post().uri("/orders").header("Idempotency-Key", "k1")
                .contentType(MediaType.APPLICATION_JSON).content(VALID_BODY))
                .hasStatus(HttpStatus.CREATED)
                .hasHeader("Location", "/orders/" + order.getId())
                .bodyJson().extractingPath("$.totalPaise").isEqualTo(500);
    }

    @Test
    void replayReturns200WithReplayHeader() {
        when(orderService.placeOrder(any())).thenReturn(new PlaceOrderResult(sampleOrder(), false));

        assertThat(mvc.post().uri("/orders").header("Idempotency-Key", "k1")
                .contentType(MediaType.APPLICATION_JSON).content(VALID_BODY))
                .hasStatusOk()
                .hasHeader("Idempotent-Replayed", "true");
    }

    @Test
    void missingIdempotencyKeyIs400() {
        assertThat(mvc.post().uri("/orders").contentType(MediaType.APPLICATION_JSON).content(VALID_BODY))
                .hasStatus(HttpStatus.BAD_REQUEST);
        verifyNoInteractions(orderService);
    }

    @Test
    void invalidBodyIs400() {
        String body = """
                {"customerId":"","items":[{"productId":"p1","quantity":0,"unitPricePaise":-1}]}
                """;

        assertThat(mvc.post().uri("/orders").header("Idempotency-Key", "k1")
                .contentType(MediaType.APPLICATION_JSON).content(body))
                .hasStatus(HttpStatus.BAD_REQUEST);
        verifyNoInteractions(orderService);
    }

    @Test
    void missingPriceIs400() {
        String body = """
                {"customerId":"c1","items":[{"productId":"p1","quantity":1}]}
                """;

        assertThat(mvc.post().uri("/orders").header("Idempotency-Key", "k1")
                .contentType(MediaType.APPLICATION_JSON).content(body))
                .hasStatus(HttpStatus.BAD_REQUEST);
    }

    @Test
    void absurdPriceIs400() {
        String body = """
                {"customerId":"c1","items":[{"productId":"p1","quantity":1000,"unitPricePaise":9223372036854775807}]}
                """;

        assertThat(mvc.post().uri("/orders").header("Idempotency-Key", "k1")
                .contentType(MediaType.APPLICATION_JSON).content(body))
                .hasStatus(HttpStatus.BAD_REQUEST);
        verifyNoInteractions(orderService);
    }

    @Test
    void reusedKeyIs422ProblemDetail() {
        when(orderService.placeOrder(any())).thenThrow(new IdempotencyKeyReusedException("k1"));

        assertThat(mvc.post().uri("/orders").header("Idempotency-Key", "k1")
                .contentType(MediaType.APPLICATION_JSON).content(VALID_BODY))
                .hasStatus(HttpStatus.UNPROCESSABLE_CONTENT)
                .bodyJson().extractingPath("$.detail").asString().contains("k1");
    }

    @Test
    void unknownOrderIs404() {
        UUID id = UUID.randomUUID();
        when(orderService.getOrder(id)).thenThrow(new OrderNotFoundException(id));

        assertThat(mvc.get().uri("/orders/{id}", id)).hasStatus(HttpStatus.NOT_FOUND);
    }

    @Test
    void recentOrdersListsSummaries() {
        when(orderService.recentOrders(5)).thenReturn(List.of(sampleOrder()));

        assertThat(mvc.get().uri("/orders?limit=5"))
                .hasStatusOk()
                .bodyJson().extractingPath("$[0].status").isEqualTo("PENDING");
    }

    @Test
    void recentOrdersRejectsHugeLimit() {
        assertThat(mvc.get().uri("/orders?limit=5000")).hasStatus(HttpStatus.BAD_REQUEST);
    }

    @Test
    void malformedIdIs400() {
        assertThat(mvc.get().uri("/orders/not-a-uuid")).hasStatus(HttpStatus.BAD_REQUEST);
    }
}
