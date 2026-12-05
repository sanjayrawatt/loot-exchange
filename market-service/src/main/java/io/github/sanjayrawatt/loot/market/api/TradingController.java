package io.github.sanjayrawatt.loot.market.api;

import io.github.sanjayrawatt.loot.market.api.Dtos.BuyOrderResponse;
import io.github.sanjayrawatt.loot.market.api.Dtos.ListingResponse;
import io.github.sanjayrawatt.loot.market.api.Dtos.PlaceBuyOrderRequest;
import io.github.sanjayrawatt.loot.market.api.Dtos.PlaceListingRequest;
import io.github.sanjayrawatt.loot.market.domain.BuyOrderRepository;
import io.github.sanjayrawatt.loot.market.domain.ListingRepository;
import io.github.sanjayrawatt.loot.market.service.NotFoundException;
import io.github.sanjayrawatt.loot.market.service.Placed;
import io.github.sanjayrawatt.loot.market.service.TradingService;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;
import org.springframework.data.domain.Limit;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.net.URI;
import java.security.Principal;
import java.util.List;
import java.util.UUID;
import java.util.function.Function;

@RestController
public class TradingController {

    static final String IDEMPOTENCY_KEY = "Idempotency-Key";
    static final String REPLAYED = "Idempotent-Replayed";

    private final TradingService trading;
    private final ListingRepository listings;
    private final BuyOrderRepository buyOrders;

    public TradingController(TradingService trading, ListingRepository listings, BuyOrderRepository buyOrders) {
        this.trading = trading;
        this.listings = listings;
        this.buyOrders = buyOrders;
    }

    @PostMapping("/listings")
    public ResponseEntity<ListingResponse> placeListing(
            @RequestHeader(IDEMPOTENCY_KEY) @NotBlank @Size(max = 100) String key,
            @Valid @RequestBody PlaceListingRequest request, Principal me) {
        var placed = trading.placeListing(key, me.getName(), request.itemId(), request.price());
        return respond(placed, ListingResponse::from, "/listings/" + placed.value().getListingId());
    }

    @GetMapping("/listings/{id}")
    public ListingResponse getListing(@PathVariable UUID id) {
        return listings.findById(id).map(ListingResponse::from).orElseThrow(() -> new NotFoundException("listing " + id));
    }

    @DeleteMapping("/listings/{id}")
    public ResponseEntity<ListingResponse> cancelListing(@PathVariable UUID id, Principal me) {
        return ResponseEntity.accepted().body(ListingResponse.from(trading.cancelListing(id, me.getName())));
    }

    @PostMapping("/buy-orders")
    public ResponseEntity<BuyOrderResponse> placeBuyOrder(
            @RequestHeader(IDEMPOTENCY_KEY) @NotBlank @Size(max = 100) String key,
            @Valid @RequestBody PlaceBuyOrderRequest request, Principal me) {
        var placed = trading.placeBuyOrder(key, me.getName(), request.itemType(), request.maxPrice());
        return respond(placed, BuyOrderResponse::from, "/buy-orders/" + placed.value().getBuyOrderId());
    }

    @GetMapping("/buy-orders/{id}")
    public BuyOrderResponse getBuyOrder(@PathVariable UUID id) {
        return buyOrders.findById(id).map(BuyOrderResponse::from)
                .orElseThrow(() -> new NotFoundException("buy order " + id));
    }

    @DeleteMapping("/buy-orders/{id}")
    public ResponseEntity<BuyOrderResponse> cancelBuyOrder(@PathVariable UUID id, Principal me) {
        return ResponseEntity.accepted().body(BuyOrderResponse.from(trading.cancelBuyOrder(id, me.getName())));
    }

    @GetMapping("/me/listings")
    public List<ListingResponse> myListings(Principal me,
                                            @RequestParam(defaultValue = "50") @Min(1) @Max(200) int limit) {
        return listings.findBySellerIdOrderByCreatedAtDesc(me.getName(), Limit.of(limit)).stream()
                .map(ListingResponse::from).toList();
    }

    @GetMapping("/me/buy-orders")
    public List<BuyOrderResponse> myBuyOrders(Principal me,
                                              @RequestParam(defaultValue = "50") @Min(1) @Max(200) int limit) {
        return buyOrders.findByBuyerIdOrderByCreatedAtDesc(me.getName(), Limit.of(limit)).stream()
                .map(BuyOrderResponse::from).toList();
    }

    private static <T, R> ResponseEntity<R> respond(Placed<T> placed, Function<T, R> mapper, String location) {
        R body = mapper.apply(placed.value());
        if (placed.created()) {
            return ResponseEntity.created(URI.create(location)).body(body);
        }
        return ResponseEntity.ok().header(REPLAYED, "true").body(body);
    }
}
