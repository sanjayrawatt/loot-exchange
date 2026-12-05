package io.github.sanjayrawatt.loot.market.api;

import io.github.sanjayrawatt.loot.market.domain.BuyOrder;
import io.github.sanjayrawatt.loot.market.domain.BuyOrderStatus;
import io.github.sanjayrawatt.loot.market.domain.Listing;
import io.github.sanjayrawatt.loot.market.domain.ListingStatus;
import io.github.sanjayrawatt.loot.market.domain.MarketEvent;
import io.github.sanjayrawatt.loot.market.domain.Trade;
import io.github.sanjayrawatt.loot.market.domain.TradeStatus;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

public final class Dtos {

    public static final long MAX_PRICE = 1_000_000_000L;

    private Dtos() {
    }

    public record PlaceListingRequest(@NotBlank @Size(max = 64) String sellerId, @NotNull UUID itemId,
                                      @NotNull @Min(1) @Max(MAX_PRICE) Long price) {}

    public record PlaceBuyOrderRequest(@NotBlank @Size(max = 64) String buyerId,
                                       @NotBlank @Size(max = 64) String itemType,
                                       @NotNull @Min(1) @Max(MAX_PRICE) Long maxPrice) {}

    public record ListingResponse(UUID listingId, String sellerId, UUID itemId, String itemType, long price,
                                  ListingStatus status, String reason, Instant createdAt, Instant updatedAt) {
        public static ListingResponse from(Listing l) {
            return new ListingResponse(l.getListingId(), l.getSellerId(), l.getItemId(), l.getItemType(), l.getPrice(),
                    l.getStatus(), l.getReason(), l.getCreatedAt(), l.getUpdatedAt());
        }
    }

    public record BuyOrderResponse(UUID buyOrderId, String buyerId, String itemType, long maxPrice,
                                   BuyOrderStatus status, String reason, Instant createdAt, Instant updatedAt) {
        public static BuyOrderResponse from(BuyOrder o) {
            return new BuyOrderResponse(o.getBuyOrderId(), o.getBuyerId(), o.getItemType(), o.getMaxPrice(),
                    o.getStatus(), o.getReason(), o.getCreatedAt(), o.getUpdatedAt());
        }
    }

    public record TradeResponse(UUID tradeId, UUID listingId, UUID buyOrderId, UUID itemId, String itemType,
                                String sellerId, String buyerId, long price, long fee, TradeStatus status,
                                String reason, Instant createdAt, Instant settledAt) {
        public static TradeResponse from(Trade t) {
            return new TradeResponse(t.getTradeId(), t.getListingId(), t.getBuyOrderId(), t.getItemId(),
                    t.getItemType(), t.getSellerId(), t.getBuyerId(), t.getPrice(), t.getFee(), t.getStatus(),
                    t.getReason(), t.getCreatedAt(), t.getSettledAt());
        }
    }

    public record Level(long price, long orders) {}

    public record BookResponse(String itemType, List<Level> asks, List<Level> bids) {}

    public record EventResponse(Instant at, String statusAfter, String description) {
        public static EventResponse from(MarketEvent e) {
            return new EventResponse(e.getAt(), e.getStatusAfter(), e.getDescription());
        }
    }
}
