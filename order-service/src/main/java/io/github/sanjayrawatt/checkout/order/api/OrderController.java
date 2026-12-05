package io.github.sanjayrawatt.checkout.order.api;

import io.github.sanjayrawatt.checkout.order.domain.Order;
import io.github.sanjayrawatt.checkout.order.service.OrderService;
import io.github.sanjayrawatt.checkout.order.service.PlaceOrderCommand;
import io.github.sanjayrawatt.checkout.order.service.PlaceOrderResult;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.net.URI;
import java.time.Instant;
import java.util.List;
import java.util.UUID;

@RestController
@RequestMapping("/orders")
public class OrderController {

    static final String IDEMPOTENCY_KEY = "Idempotency-Key";
    static final String REPLAYED = "Idempotent-Replayed";

    private final OrderService orderService;

    public OrderController(OrderService orderService) {
        this.orderService = orderService;
    }

    @PostMapping
    public ResponseEntity<OrderResponse> placeOrder(
            @RequestHeader(IDEMPOTENCY_KEY) @NotBlank @Size(max = 100) String idempotencyKey,
            @Valid @RequestBody PlaceOrderRequest request) {
        var items = request.items().stream()
                .map(i -> new Order.NewItem(i.productId(), i.quantity(), i.unitPricePaise()))
                .toList();
        PlaceOrderResult result = orderService.placeOrder(
                new PlaceOrderCommand(idempotencyKey, request.customerId(), items));
        OrderResponse body = OrderResponse.from(result.order());
        if (result.created()) {
            return ResponseEntity.created(URI.create("/orders/" + body.id())).body(body);
        }
        return ResponseEntity.ok().header(REPLAYED, "true").body(body);
    }

    @GetMapping("/{id}")
    public OrderResponse getOrder(@PathVariable UUID id) {
        return OrderResponse.from(orderService.getOrder(id));
    }

    public record TimelineEntry(Instant at, String statusAfter, String description) {}

    @GetMapping("/{id}/events")
    public List<TimelineEntry> getTimeline(@PathVariable UUID id) {
        return orderService.getTimeline(id).stream()
                .map(e -> new TimelineEntry(e.getAt(), e.getStatusAfter(), e.getDescription()))
                .toList();
    }
}
