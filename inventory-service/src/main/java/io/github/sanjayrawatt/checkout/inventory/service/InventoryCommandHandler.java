package io.github.sanjayrawatt.checkout.inventory.service;

import io.github.sanjayrawatt.checkout.contracts.InventoryCommand;
import io.github.sanjayrawatt.checkout.contracts.InventoryCommand.ReleaseStock;
import io.github.sanjayrawatt.checkout.contracts.InventoryCommand.ReserveStock;
import io.github.sanjayrawatt.checkout.contracts.InventoryReply;
import io.github.sanjayrawatt.checkout.contracts.InventoryReply.StockRejected;
import io.github.sanjayrawatt.checkout.contracts.InventoryReply.StockReleased;
import io.github.sanjayrawatt.checkout.contracts.InventoryReply.StockReserved;
import io.github.sanjayrawatt.checkout.contracts.Topics;
import io.github.sanjayrawatt.checkout.inventory.domain.Product;
import io.github.sanjayrawatt.checkout.inventory.domain.ProductRepository;
import io.github.sanjayrawatt.checkout.inventory.domain.Reservation;
import io.github.sanjayrawatt.checkout.inventory.domain.ReservationLine;
import io.github.sanjayrawatt.checkout.inventory.domain.ReservationRepository;
import io.github.sanjayrawatt.checkout.inventory.domain.ReservationStatus;
import io.github.sanjayrawatt.checkout.messaging.Inbox;
import io.github.sanjayrawatt.checkout.messaging.Outbox;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Clock;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import java.util.UUID;
import java.util.function.Function;
import java.util.stream.Collectors;

@Service
public class InventoryCommandHandler {

    private final Inbox inbox;
    private final Outbox outbox;
    private final ProductRepository products;
    private final ReservationRepository reservations;
    private final Clock clock;

    public InventoryCommandHandler(Inbox inbox, Outbox outbox, ProductRepository products,
                                   ReservationRepository reservations, Clock clock) {
        this.inbox = inbox;
        this.outbox = outbox;
        this.products = products;
        this.reservations = reservations;
        this.clock = clock;
    }

    @Transactional
    public void handle(InventoryCommand command) {
        if (!inbox.firstDelivery(command.messageId())) {
            return;
        }
        InventoryReply reply = switch (command) {
            case ReserveStock reserve -> reserve(reserve);
            case ReleaseStock release -> release(release);
        };
        outbox.enqueue(Topics.INVENTORY_REPLIES, InventoryReply.class, reply);
    }

    private InventoryReply reserve(ReserveStock command) {
        UUID orderId = command.orderId();
        var existing = reservations.findById(orderId);
        if (existing.isPresent()) {
            return replyFor(existing.get());
        }

        Map<String, Integer> wanted = command.lines().stream()
                .collect(Collectors.toMap(InventoryCommand.Line::productId, InventoryCommand.Line::quantity,
                        Integer::sum, TreeMap::new));
        Map<String, Product> locked = products.lockAllInIdOrder(wanted.keySet()).stream()
                .collect(Collectors.toMap(Product::getProductId, Function.identity()));

        Instant now = clock.instant();
        for (var entry : wanted.entrySet()) {
            Product product = locked.get(entry.getKey());
            if (product == null) {
                return rejectAndSave(orderId, "unknown product " + entry.getKey(), now);
            }
            if (!product.canReserve(entry.getValue())) {
                return rejectAndSave(orderId, "not enough stock for " + entry.getKey(), now);
            }
        }

        wanted.forEach((productId, quantity) -> locked.get(productId).reserve(quantity));
        List<ReservationLine> lines = wanted.entrySet().stream()
                .map(e -> new ReservationLine(e.getKey(), e.getValue()))
                .toList();
        reservations.save(Reservation.reserved(orderId, lines, now));
        return new StockReserved(UUID.randomUUID(), orderId);
    }

    private InventoryReply release(ReleaseStock command) {
        UUID orderId = command.orderId();
        Instant now = clock.instant();
        var existing = reservations.findById(orderId);
        if (existing.isEmpty()) {
            reservations.save(Reservation.releasedBeforeReserve(orderId, now));
        } else if (existing.get().getStatus() == ReservationStatus.RESERVED) {
            Reservation reservation = existing.get();
            Map<String, Integer> held = reservation.getLines().stream()
                    .collect(Collectors.toMap(ReservationLine::productId, ReservationLine::quantity));
            products.lockAllInIdOrder(held.keySet()).forEach(p -> p.release(held.get(p.getProductId())));
            reservation.markReleased(now);
        }
        return new StockReleased(UUID.randomUUID(), orderId);
    }

    private InventoryReply rejectAndSave(UUID orderId, String reason, Instant now) {
        reservations.save(Reservation.rejected(orderId, reason, now));
        return new StockRejected(UUID.randomUUID(), orderId, reason);
    }

    private static InventoryReply replyFor(Reservation reservation) {
        UUID orderId = reservation.getOrderId();
        return switch (reservation.getStatus()) {
            case RESERVED -> new StockReserved(UUID.randomUUID(), orderId);
            case REJECTED -> new StockRejected(UUID.randomUUID(), orderId, reservation.getReason());
            case RELEASED -> new StockRejected(UUID.randomUUID(), orderId, "order already released");
        };
    }
}
