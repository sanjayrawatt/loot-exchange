package io.github.sanjayrawatt.checkout.inventory.domain;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

@Entity
@Table(name = "products")
public class Product {

    @Id
    @Column(name = "product_id", length = 64)
    private String productId;

    @Column(nullable = false)
    private int available;

    @Column(nullable = false)
    private int reserved;

    protected Product() {
    }

    public Product(String productId, int available) {
        if (available < 0) {
            throw new IllegalArgumentException("available must be >= 0");
        }
        this.productId = productId;
        this.available = available;
    }

    public String getProductId() {
        return productId;
    }

    public int getAvailable() {
        return available;
    }

    public int getReserved() {
        return reserved;
    }

    public boolean canReserve(int quantity) {
        return available >= quantity;
    }

    public void reserve(int quantity) {
        if (!canReserve(quantity)) {
            throw new IllegalStateException("not enough stock for " + productId);
        }
        available -= quantity;
        reserved += quantity;
    }

    public void release(int quantity) {
        if (reserved < quantity) {
            throw new IllegalStateException("cannot release more than reserved for " + productId);
        }
        reserved -= quantity;
        available += quantity;
    }

    public void setAvailable(int available) {
        if (available < 0) {
            throw new IllegalArgumentException("available must be >= 0");
        }
        this.available = available;
    }
}
