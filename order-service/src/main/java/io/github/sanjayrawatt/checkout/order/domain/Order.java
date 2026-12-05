package io.github.sanjayrawatt.checkout.order.domain;

import jakarta.persistence.CascadeType;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Id;
import jakarta.persistence.OneToMany;
import jakarta.persistence.Table;
import jakarta.persistence.Version;

import java.time.Instant;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.UUID;

@Entity
@Table(name = "orders")
public class Order {

    @Id
    private UUID id;

    @Column(name = "customer_id", nullable = false, length = 64)
    private String customerId;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false)
    private OrderStatus status;

    @Column(name = "total_paise", nullable = false)
    private long totalPaise;

    @Column(name = "idempotency_key", nullable = false, updatable = false, length = 100)
    private String idempotencyKey;

    @Column(name = "request_hash", nullable = false, updatable = false, length = 64)
    private String requestHash;

    @Column(name = "created_at", nullable = false, updatable = false)
    private Instant createdAt;

    @Column(name = "updated_at", nullable = false)
    private Instant updatedAt;

    @Version
    private long version;

    @OneToMany(mappedBy = "order", cascade = CascadeType.ALL, orphanRemoval = true)
    private List<OrderItem> items = new ArrayList<>();

    protected Order() {
    }

    public static Order place(String customerId, String idempotencyKey, String requestHash,
                              List<NewItem> newItems, Instant now) {
        if (newItems.isEmpty()) {
            throw new InvalidOrderException("order needs at least one item");
        }
        long distinctProducts = newItems.stream().map(NewItem::productId).distinct().count();
        if (distinctProducts != newItems.size()) {
            throw new InvalidOrderException("each product may appear only once per order");
        }
        Order order = new Order();
        order.id = UUID.randomUUID();
        order.customerId = customerId;
        order.idempotencyKey = idempotencyKey;
        order.requestHash = requestHash;
        order.status = OrderStatus.PENDING;
        order.createdAt = now;
        order.updatedAt = now;
        long total = 0;
        for (NewItem item : newItems) {
            OrderItem line = new OrderItem(order, item.productId(), item.quantity(), item.unitPricePaise());
            order.items.add(line);
            total = Math.addExact(total, line.lineTotalPaise());
        }
        order.totalPaise = total;
        return order;
    }

    public record NewItem(String productId, int quantity, long unitPricePaise) {}

    public UUID getId() {
        return id;
    }

    public String getCustomerId() {
        return customerId;
    }

    public OrderStatus getStatus() {
        return status;
    }

    public long getTotalPaise() {
        return totalPaise;
    }

    public String getIdempotencyKey() {
        return idempotencyKey;
    }

    public String getRequestHash() {
        return requestHash;
    }

    public Instant getCreatedAt() {
        return createdAt;
    }

    public Instant getUpdatedAt() {
        return updatedAt;
    }

    public long getVersion() {
        return version;
    }

    public List<OrderItem> getItems() {
        return Collections.unmodifiableList(items);
    }
}
