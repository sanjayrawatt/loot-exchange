package io.github.sanjayrawatt.checkout.payment.domain;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

@Entity
@Table(name = "wallets")
public class Wallet {

    @Id
    @Column(name = "customer_id", length = 64)
    private String customerId;

    @Column(name = "balance_paise", nullable = false)
    private long balancePaise;

    protected Wallet() {
    }

    public Wallet(String customerId, long balancePaise) {
        if (balancePaise < 0) {
            throw new IllegalArgumentException("balance must be >= 0");
        }
        this.customerId = customerId;
        this.balancePaise = balancePaise;
    }

    public String getCustomerId() {
        return customerId;
    }

    public long getBalancePaise() {
        return balancePaise;
    }

    public boolean canPay(long amountPaise) {
        return balancePaise >= amountPaise;
    }

    public void debit(long amountPaise) {
        if (amountPaise < 0 || !canPay(amountPaise)) {
            throw new IllegalStateException("cannot debit " + amountPaise + " from " + customerId);
        }
        balancePaise -= amountPaise;
    }

    public void credit(long amountPaise) {
        if (amountPaise < 0) {
            throw new IllegalArgumentException("credit must be >= 0");
        }
        balancePaise = Math.addExact(balancePaise, amountPaise);
    }

    public void setBalance(long balancePaise) {
        if (balancePaise < 0) {
            throw new IllegalArgumentException("balance must be >= 0");
        }
        this.balancePaise = balancePaise;
    }
}
