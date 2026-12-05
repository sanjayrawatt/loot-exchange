package io.github.sanjayrawatt.loot.item.domain;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

import java.time.Instant;
import java.util.UUID;

@Entity
@Table(name = "items")
public class Item {

    @Id
    @Column(name = "item_id")
    private UUID itemId;

    @Column(name = "type_id", nullable = false, length = 64)
    private String typeId;

    @Column(name = "owner_id", nullable = false, length = 64)
    private String ownerId;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 20)
    private ItemState state;

    @Column(name = "escrow_saga_id")
    private UUID escrowSagaId;

    @Column(name = "created_at", nullable = false)
    private Instant createdAt;

    protected Item() {
    }

    public static Item mint(String typeId, String ownerId, Instant now) {
        Item item = new Item();
        item.itemId = UUID.randomUUID();
        item.typeId = typeId;
        item.ownerId = ownerId;
        item.state = ItemState.OWNED;
        item.createdAt = now;
        return item;
    }

    public boolean isEscrowedFor(UUID sagaId) {
        return state == ItemState.ESCROWED && sagaId.equals(escrowSagaId);
    }

    public void escrow(UUID sagaId) {
        if (state != ItemState.OWNED) {
            throw new IllegalStateException("item " + itemId + " is not free to escrow");
        }
        state = ItemState.ESCROWED;
        escrowSagaId = sagaId;
    }

    public void releaseEscrow() {
        state = ItemState.OWNED;
        escrowSagaId = null;
    }

    public void transferTo(String newOwner) {
        ownerId = newOwner;
        releaseEscrow();
    }

    public UUID getItemId() {
        return itemId;
    }

    public String getTypeId() {
        return typeId;
    }

    public String getOwnerId() {
        return ownerId;
    }

    public ItemState getState() {
        return state;
    }

    public UUID getEscrowSagaId() {
        return escrowSagaId;
    }

    public Instant getCreatedAt() {
        return createdAt;
    }
}
