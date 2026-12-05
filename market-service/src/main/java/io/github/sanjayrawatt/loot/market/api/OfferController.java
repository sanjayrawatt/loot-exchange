package io.github.sanjayrawatt.loot.market.api;

import io.github.sanjayrawatt.loot.market.domain.OfferReservation;
import io.github.sanjayrawatt.loot.market.domain.OfferReservationRepository;
import io.github.sanjayrawatt.loot.market.domain.OfferSide;
import io.github.sanjayrawatt.loot.market.domain.OfferStatus;
import io.github.sanjayrawatt.loot.market.domain.TradeOffer;
import io.github.sanjayrawatt.loot.market.domain.TradeOfferRepository;
import io.github.sanjayrawatt.loot.market.service.ForbiddenException;
import io.github.sanjayrawatt.loot.market.service.NotFoundException;
import io.github.sanjayrawatt.loot.market.service.OfferService;
import io.github.sanjayrawatt.loot.market.service.OfferService.NewOffer;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.PositiveOrZero;
import jakarta.validation.constraints.Size;
import org.springframework.data.domain.Limit;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.net.URI;
import java.security.Principal;
import java.time.Instant;
import java.util.List;
import java.util.UUID;

@RestController
public class OfferController {

    public record CreateOfferRequest(@NotBlank @Size(max = 64) String recipientId,
                                     @NotNull @Size(max = OfferService.MAX_ITEMS_PER_SIDE) List<@NotNull UUID> proposerItems,
                                     @NotNull @PositiveOrZero @Max(Dtos.MAX_PRICE) Long proposerCoins,
                                     @NotNull @Size(max = OfferService.MAX_ITEMS_PER_SIDE) List<@NotNull UUID> recipientItems,
                                     @NotNull @PositiveOrZero @Max(Dtos.MAX_PRICE) Long recipientCoins) {}

    public record OfferResponse(UUID offerId, String proposerId, String recipientId, List<UUID> proposerItems,
                                long proposerCoins, List<UUID> recipientItems, long recipientCoins, OfferStatus status,
                                String reason, Instant createdAt, Instant updatedAt, Instant expiresAt) {}

    private final OfferService offerService;
    private final TradeOfferRepository offers;
    private final OfferReservationRepository reservations;

    public OfferController(OfferService offerService, TradeOfferRepository offers,
                           OfferReservationRepository reservations) {
        this.offerService = offerService;
        this.offers = offers;
        this.reservations = reservations;
    }

    @PostMapping("/offers")
    public ResponseEntity<OfferResponse> propose(
            @RequestHeader(TradingController.IDEMPOTENCY_KEY) @NotBlank @Size(max = 100) String key,
            @Valid @RequestBody CreateOfferRequest r, Principal me) {
        var placed = offerService.propose(key, new NewOffer(me.getName(), r.recipientId(), r.proposerItems(),
                r.proposerCoins(), r.recipientItems(), r.recipientCoins()));
        OfferResponse body = toResponse(placed.value());
        if (placed.created()) {
            return ResponseEntity.created(URI.create("/offers/" + body.offerId())).body(body);
        }
        return ResponseEntity.ok().header(TradingController.REPLAYED, "true").body(body);
    }

    @GetMapping("/offers/{id}")
    public OfferResponse get(@PathVariable UUID id, Principal me) {
        TradeOffer offer = offers.findById(id).orElseThrow(() -> new NotFoundException("offer " + id));
        if (!offer.getProposerId().equals(me.getName()) && !offer.getRecipientId().equals(me.getName())) {
            throw new ForbiddenException("only the two players in an offer can see it");
        }
        return toResponse(offer);
    }

    @PostMapping("/offers/{id}/accept")
    public ResponseEntity<OfferResponse> accept(@PathVariable UUID id, Principal me) {
        return ResponseEntity.accepted().body(toResponse(offerService.accept(id, me.getName())));
    }

    @PostMapping("/offers/{id}/decline")
    public ResponseEntity<OfferResponse> decline(@PathVariable UUID id, Principal me) {
        return ResponseEntity.accepted().body(toResponse(offerService.decline(id, me.getName())));
    }

    @PostMapping("/offers/{id}/cancel")
    public ResponseEntity<OfferResponse> cancel(@PathVariable UUID id, Principal me) {
        return ResponseEntity.accepted().body(toResponse(offerService.cancel(id, me.getName())));
    }

    @GetMapping("/me/offers")
    public List<OfferResponse> mine(Principal me, @RequestParam(defaultValue = "20") @Min(1) @Max(100) int limit) {
        return offers.findForPlayer(me.getName(), Limit.of(limit)).stream().map(this::toResponse).toList();
    }

    private OfferResponse toResponse(TradeOffer o) {
        List<OfferReservation> rs = reservations.findByOfferId(o.getOfferId());
        return new OfferResponse(o.getOfferId(), o.getProposerId(), o.getRecipientId(), items(rs, OfferSide.PROPOSER),
                o.getProposerCoins(), items(rs, OfferSide.RECIPIENT), o.getRecipientCoins(), o.getStatus(),
                o.getReason(), o.getCreatedAt(), o.getUpdatedAt(), o.getExpiresAt());
    }

    private static List<UUID> items(List<OfferReservation> rs, OfferSide side) {
        return rs.stream().filter(r -> r.getSide() == side && r.isItem()).map(OfferReservation::getItemId).toList();
    }
}
