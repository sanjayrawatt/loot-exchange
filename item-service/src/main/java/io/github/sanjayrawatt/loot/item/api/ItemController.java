package io.github.sanjayrawatt.loot.item.api;

import io.github.sanjayrawatt.loot.item.domain.Item;
import io.github.sanjayrawatt.loot.item.domain.ItemRepository;
import io.github.sanjayrawatt.loot.item.domain.ItemState;
import io.github.sanjayrawatt.loot.item.domain.ItemTransferRepository;
import io.github.sanjayrawatt.loot.item.domain.ItemType;
import io.github.sanjayrawatt.loot.item.domain.ItemTypeRepository;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.server.ResponseStatusException;

import java.net.URI;
import java.time.Clock;
import java.time.Instant;
import java.util.List;
import java.util.UUID;

@RestController
public class ItemController {

    public record ItemTypeRequest(@NotBlank @Size(max = 100) String name,
                                  @NotBlank @Pattern(regexp = "COMMON|RARE|EPIC|LEGENDARY") String rarity) {}

    public record ItemTypeResponse(String typeId, String name, String rarity) {
        static ItemTypeResponse from(ItemType t) {
            return new ItemTypeResponse(t.getTypeId(), t.getName(), t.getRarity());
        }
    }

    public record MintRequest(@NotBlank @Size(max = 64) String typeId, @NotBlank @Size(max = 64) String ownerId) {}

    public record ItemResponse(UUID itemId, String typeId, String ownerId, ItemState state, Instant createdAt) {
        static ItemResponse from(Item i) {
            return new ItemResponse(i.getItemId(), i.getTypeId(), i.getOwnerId(), i.getState(), i.getCreatedAt());
        }
    }

    public record TransferResponse(UUID tradeId, String fromPlayer, String toPlayer, Instant at) {}

    public record ItemDetails(ItemResponse item, List<TransferResponse> history) {}

    private final ItemTypeRepository types;
    private final ItemRepository items;
    private final ItemTransferRepository transfers;
    private final Clock clock;

    public ItemController(ItemTypeRepository types, ItemRepository items, ItemTransferRepository transfers,
                          Clock clock) {
        this.types = types;
        this.items = items;
        this.transfers = transfers;
        this.clock = clock;
    }

    @PutMapping("/item-types/{typeId}")
    @Transactional
    public ItemTypeResponse putType(@PathVariable @Size(max = 64) String typeId,
                                    @Valid @RequestBody ItemTypeRequest request) {
        ItemType type = types.findById(typeId)
                .orElseGet(() -> types.save(new ItemType(typeId, request.name(), request.rarity())));
        type.rename(request.name(), request.rarity());
        return ItemTypeResponse.from(type);
    }

    @GetMapping("/item-types")
    public List<ItemTypeResponse> listTypes() {
        return types.findAll().stream().map(ItemTypeResponse::from).toList();
    }

    @PostMapping("/items")
    public ResponseEntity<ItemResponse> mint(@Valid @RequestBody MintRequest request) {
        if (!types.existsById(request.typeId())) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "unknown item type " + request.typeId());
        }
        Item item = items.save(Item.mint(request.typeId(), request.ownerId(), clock.instant()));
        return ResponseEntity.created(URI.create("/items/" + item.getItemId())).body(ItemResponse.from(item));
    }

    @GetMapping("/items/{itemId}")
    public ItemDetails get(@PathVariable UUID itemId) {
        Item item = items.findById(itemId)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "unknown item " + itemId));
        List<TransferResponse> history = transfers.findByItemIdOrderByIdAsc(itemId).stream()
                .map(t -> new TransferResponse(t.getTradeId(), t.getFromPlayer(), t.getToPlayer(), t.getAt()))
                .toList();
        return new ItemDetails(ItemResponse.from(item), history);
    }

    @GetMapping("/players/{playerId}/items")
    public List<ItemResponse> playerItems(@PathVariable String playerId) {
        return items.findByOwnerIdOrderByCreatedAt(playerId).stream().map(ItemResponse::from).toList();
    }
}
