package io.github.sanjayrawatt.checkout.payment.domain;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

import java.time.Instant;
import java.util.UUID;

@Entity
@Table(name = "payments")
public class Payment {

    @Id
    @Column(name = "order_id")
    private UUID orderId;

    @Column(name = "payment_id", nullable = false)
    private UUID paymentId;

    @Column(name = "customer_id", length = 64)
    private String customerId;

    @Column(name = "amount_paise", nullable = false)
    private long amountPaise;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 20)
    private PaymentStatus status;

    @Column(length = 200)
    private String reason;

    @Column(name = "updated_at", nullable = false)
    private Instant updatedAt;

    protected Payment() {
    }

    private Payment(UUID orderId, String customerId, long amountPaise, PaymentStatus status, String reason,
                    Instant now) {
        this.orderId = orderId;
        this.paymentId = UUID.randomUUID();
        this.customerId = customerId;
        this.amountPaise = amountPaise;
        this.status = status;
        this.reason = reason;
        this.updatedAt = now;
    }

    public static Payment charged(UUID orderId, String customerId, long amountPaise, Instant now) {
        return new Payment(orderId, customerId, amountPaise, PaymentStatus.CHARGED, null, now);
    }

    public static Payment declined(UUID orderId, String customerId, long amountPaise, String reason, Instant now) {
        return new Payment(orderId, customerId, amountPaise, PaymentStatus.DECLINED, reason, now);
    }

    public static Payment refundedBeforeCharge(UUID orderId, Instant now) {
        return new Payment(orderId, null, 0, PaymentStatus.REFUNDED, "refunded before charge", now);
    }

    public void markRefunded(Instant now) {
        this.status = PaymentStatus.REFUNDED;
        this.updatedAt = now;
    }

    public UUID getOrderId() {
        return orderId;
    }

    public UUID getPaymentId() {
        return paymentId;
    }

    public String getCustomerId() {
        return customerId;
    }

    public long getAmountPaise() {
        return amountPaise;
    }

    public PaymentStatus getStatus() {
        return status;
    }

    public String getReason() {
        return reason;
    }
}
