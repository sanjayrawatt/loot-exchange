package io.github.sanjayrawatt.loot.item.domain;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

@Entity
@Table(name = "item_types")
public class ItemType {

    @Id
    @Column(name = "type_id", length = 64)
    private String typeId;

    @Column(nullable = false, length = 100)
    private String name;

    @Column(nullable = false, length = 20)
    private String rarity;

    protected ItemType() {
    }

    public ItemType(String typeId, String name, String rarity) {
        this.typeId = typeId;
        this.name = name;
        this.rarity = rarity;
    }

    public void rename(String name, String rarity) {
        this.name = name;
        this.rarity = rarity;
    }

    public String getTypeId() {
        return typeId;
    }

    public String getName() {
        return name;
    }

    public String getRarity() {
        return rarity;
    }
}
