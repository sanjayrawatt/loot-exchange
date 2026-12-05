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

    @Column(name = "cancel_reason", length = 200)
    private String cancelReason;

    @Column(name = "deadline_at")
    private Instant deadlineAt;

    @Column(name = "awaiting_stock_release", nullable = false)
    private boolean awaitingStockRelease;

    @Column(name = "awaiting_refund", nullable = false)
    private boolean awaitingRefund;

    @Column(name = "payment_id")
    private UUID paymentId;

    @Column(name = "compensation_attempts", nullable = false)
    private int compensationAttempts;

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

    public void awaitStock(Instant deadline) {
        this.deadlineAt = deadline;
    }

    public boolean onStockReserved(Instant now, Instant deadline) {
        if (status != OrderStatus.PENDING) {
            return false;
        }
        moveTo(OrderStatus.STOCK_RESERVED, now);
        deadlineAt = deadline;
        return true;
    }

    public boolean onStockRejected(String reason, Instant now) {
        if (status != OrderStatus.PENDING) {
            return false;
        }
        cancelReason = reason;
        moveTo(OrderStatus.CANCELLED, now);
        deadlineAt = null;
        return true;
    }

    public boolean onPaymentCharged(UUID paymentId, Instant now) {
        if (status != OrderStatus.STOCK_RESERVED) {
            return false;
        }
        this.paymentId = paymentId;
        moveTo(OrderStatus.CONFIRMED, now);
        deadlineAt = null;
        return true;
    }

    public boolean onPaymentDeclined(String reason, Instant now, Instant retryAt) {
        if (status != OrderStatus.STOCK_RESERVED) {
            return false;
        }
        startCancelling(reason, true, false, now, retryAt);
        return true;
    }

    public boolean onDeadlinePassed(Instant now, Instant retryAt) {
        switch (status) {
            case PENDING -> startCancelling("timed out waiting for stock", true, false, now, retryAt);
            case STOCK_RESERVED -> startCancelling("timed out waiting for payment", true, true, now, retryAt);
            case CANCELLING -> {
                compensationAttempts++;
                deadlineAt = retryAt;
            }
            default -> {
                return false;
            }
        }
        return true;
    }

    public boolean onStockReleased(Instant now) {
        if (status != OrderStatus.CANCELLING || !awaitingStockRelease) {
            return false;
        }
        awaitingStockRelease = false;
        finishCancellingIfDone(now);
        return true;
    }

    public boolean onPaymentRefunded(Instant now) {
        if (status != OrderStatus.CANCELLING || !awaitingRefund) {
            return false;
        }
        awaitingRefund = false;
        finishCancellingIfDone(now);
        return true;
    }

    private void startCancelling(String reason, boolean releaseStock, boolean refund, Instant now, Instant retryAt) {
        cancelReason = reason;
        awaitingStockRelease = releaseStock;
        awaitingRefund = refund;
        deadlineAt = retryAt;
        moveTo(OrderStatus.CANCELLING, now);
    }

    private void finishCancellingIfDone(Instant now) {
        if (!awaitingStockRelease && !awaitingRefund) {
            moveTo(OrderStatus.CANCELLED, now);
            deadlineAt = null;
        } else {
            updatedAt = now;
        }
    }

    private void moveTo(OrderStatus next, Instant now) {
        status = next;
        updatedAt = now;
    }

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

    public String getCancelReason() {
        return cancelReason;
    }

    public Instant getDeadlineAt() {
        return deadlineAt;
    }

    public boolean isAwaitingStockRelease() {
        return awaitingStockRelease;
    }

    public boolean isAwaitingRefund() {
        return awaitingRefund;
    }

    public int getCompensationAttempts() {
        return compensationAttempts;
    }

    public UUID getPaymentId() {
        return paymentId;
    }

    public long getVersion() {
        return version;
    }

    public List<OrderItem> getItems() {
        return Collections.unmodifiableList(items);
    }
}
