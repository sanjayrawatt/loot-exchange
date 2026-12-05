package io.github.sanjayrawatt.loot.item;

import io.github.sanjayrawatt.loot.contracts.ItemCommand.EscrowItem;
import io.github.sanjayrawatt.loot.contracts.ItemCommand.ReleaseEscrow;
import io.github.sanjayrawatt.loot.contracts.ItemCommand.TransferItem;
import io.github.sanjayrawatt.loot.contracts.ItemReply;
import io.github.sanjayrawatt.loot.item.domain.Item;
import io.github.sanjayrawatt.loot.item.domain.ItemRepository;
import io.github.sanjayrawatt.loot.item.domain.ItemState;
import io.github.sanjayrawatt.loot.item.domain.ItemTransferRepository;
import io.github.sanjayrawatt.loot.item.domain.ItemType;
import io.github.sanjayrawatt.loot.item.domain.ItemTypeRepository;
import io.github.sanjayrawatt.loot.item.service.ItemCommandHandler;
import io.github.sanjayrawatt.loot.messaging.OutboxRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import tools.jackson.databind.json.JsonMapper;

import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;

import static org.assertj.core.api.Assertions.assertThat;

@Import(TestcontainersConfiguration.class)
@SpringBootTest
class ItemCommandHandlerTest {

    @Autowired
    private ItemCommandHandler handler;

    @Autowired
    private ItemTypeRepository types;

    @Autowired
    private ItemRepository items;

    @Autowired
    private ItemTransferRepository transfers;

    @Autowired
    private OutboxRepository outbox;

    @Autowired
    private JsonMapper json;

    @BeforeEach
    void catalog() {
        types.save(new ItemType("dragon-blade", "Dragon Blade", "LEGENDARY"));
    }

    private Item mint(String owner) {
        return items.save(Item.mint("dragon-blade", owner, Instant.now()));
    }

    private Item reload(Item item) {
        return items.findById(item.getItemId()).orElseThrow();
    }

    private List<ItemReply> replies(UUID sagaId) {
        return outbox.findAll().stream()
                .filter(m -> m.getMessageKey().equals(sagaId.toString()))
                .map(m -> json.readValue(m.getPayload(), ItemReply.class))
                .toList();
    }

    private EscrowItem escrow(UUID listing, Item item, String owner) {
        return new EscrowItem(UUID.randomUUID(), listing, item.getItemId(), owner);
    }

    @Test
    void ownerCanEscrowAndReplyCarriesItemType() {
        Item item = mint("alice");
        UUID listing = UUID.randomUUID();

        handler.handle(escrow(listing, item, "alice"));

        assertThat(reload(item).getState()).isEqualTo(ItemState.ESCROWED);
        assertThat(replies(listing)).singleElement()
                .isInstanceOfSatisfying(ItemReply.ItemEscrowed.class,
                        r -> assertThat(r.itemType()).isEqualTo("dragon-blade"));
    }

    @Test
    void nonOwnerCannotEscrow() {
        Item item = mint("alice");
        UUID listing = UUID.randomUUID();

        handler.handle(escrow(listing, item, "mallory"));

        assertThat(reload(item).getState()).isEqualTo(ItemState.OWNED);
        assertThat(replies(listing)).singleElement()
                .isInstanceOfSatisfying(ItemReply.EscrowRejected.class,
                        r -> assertThat(r.reason()).isEqualTo("not the owner"));
    }

    @Test
    void itemCannotBeListedTwice() {
        Item item = mint("alice");
        UUID second = UUID.randomUUID();
        handler.handle(escrow(UUID.randomUUID(), item, "alice"));

        handler.handle(escrow(second, item, "alice"));

        assertThat(replies(second)).singleElement().isInstanceOf(ItemReply.EscrowRejected.class);
    }

    @Test
    void duplicateDeliveryIsProcessedOnce() {
        Item item = mint("alice");
        UUID listing = UUID.randomUUID();
        EscrowItem cmd = escrow(listing, item, "alice");

        handler.handle(cmd);
        handler.handle(cmd);

        assertThat(replies(listing)).hasSize(1);
    }

    @Test
    void releaseFreesTheItem() {
        Item item = mint("alice");
        UUID listing = UUID.randomUUID();
        handler.handle(escrow(listing, item, "alice"));

        handler.handle(new ReleaseEscrow(UUID.randomUUID(), listing, item.getItemId()));

        assertThat(reload(item).getState()).isEqualTo(ItemState.OWNED);
        assertThat(replies(listing)).last().isInstanceOf(ItemReply.EscrowReleased.class);
    }

    @Test
    void releaseBeforeEscrowBlocksTheLateEscrow() {
        Item item = mint("alice");
        UUID listing = UUID.randomUUID();

        handler.handle(new ReleaseEscrow(UUID.randomUUID(), listing, item.getItemId()));
        handler.handle(escrow(listing, item, "alice"));

        assertThat(reload(item).getState()).isEqualTo(ItemState.OWNED);
        assertThat(replies(listing)).last().isInstanceOf(ItemReply.EscrowRejected.class);
    }

    @Test
    void transferMovesOwnershipAndRecordsHistoryOnce() {
        Item item = mint("alice");
        UUID listing = UUID.randomUUID();
        UUID trade = UUID.randomUUID();
        handler.handle(escrow(listing, item, "alice"));

        handler.handle(new TransferItem(UUID.randomUUID(), trade, listing, item.getItemId(), "alice", "bob"));
        handler.handle(new TransferItem(UUID.randomUUID(), trade, listing, item.getItemId(), "alice", "bob"));

        Item after = reload(item);
        assertThat(after.getOwnerId()).isEqualTo("bob");
        assertThat(after.getState()).isEqualTo(ItemState.OWNED);
        assertThat(transfers.findByItemIdOrderByIdAsc(item.getItemId())).singleElement()
                .satisfies(t -> assertThat(t.getToPlayer()).isEqualTo("bob"));
        assertThat(replies(trade)).hasSize(2).allMatch(r -> r instanceof ItemReply.ItemTransferred);
    }

    @Test
    void cannotTransferAnItemThatIsNotInEscrow() {
        Item item = mint("alice");
        UUID trade = UUID.randomUUID();

        handler.handle(new TransferItem(UUID.randomUUID(), trade, UUID.randomUUID(), item.getItemId(), "alice", "bob"));

        assertThat(reload(item).getOwnerId()).isEqualTo("alice");
        assertThat(replies(trade)).singleElement().isInstanceOf(ItemReply.TransferRejected.class);
    }

    @Test
    void twentyListingsRacingForOneItemEscrowItOnce() throws Exception {
        Item item = mint("alice");
        CountDownLatch gate = new CountDownLatch(1);
        List<UUID> listings = new ArrayList<>();

        try (ExecutorService pool = Executors.newVirtualThreadPerTaskExecutor()) {
            List<Future<?>> futures = new ArrayList<>();
            for (int i = 0; i < 20; i++) {
                UUID listing = UUID.randomUUID();
                listings.add(listing);
                futures.add(pool.submit(() -> {
                    gate.await();
                    handler.handle(escrow(listing, item, "alice"));
                    return null;
                }));
            }
            gate.countDown();
            for (Future<?> f : futures) {
                f.get();
            }
        }

        long escrowed = listings.stream()
                .flatMap(l -> replies(l).stream())
                .filter(r -> r instanceof ItemReply.ItemEscrowed)
                .count();
        assertThat(escrowed).isEqualTo(1);
    }
}
