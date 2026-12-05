package io.github.sanjayrawatt.loot.wallet.api;

import io.github.sanjayrawatt.loot.wallet.domain.LedgerEntryRepository;
import io.github.sanjayrawatt.loot.wallet.domain.Wallet;
import io.github.sanjayrawatt.loot.wallet.domain.WalletRepository;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.PositiveOrZero;
import jakarta.validation.constraints.Size;
import org.springframework.data.domain.Limit;
import org.springframework.http.HttpStatus;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.server.ResponseStatusException;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

@RestController
@RequestMapping("/wallets")
public class WalletController {

    public record SetCoinsRequest(@NotNull @PositiveOrZero @Max(1_000_000_000L) Long available) {}

    public record WalletResponse(String playerId, long available, long held) {
        static WalletResponse from(Wallet w) {
            return new WalletResponse(w.getPlayerId(), w.getAvailable(), w.getHeld());
        }
    }

    public record LedgerResponse(UUID refId, long availableDelta, long heldDelta, String reason, Instant at) {}

    private final WalletRepository wallets;
    private final LedgerEntryRepository ledger;

    public WalletController(WalletRepository wallets, LedgerEntryRepository ledger) {
        this.wallets = wallets;
        this.ledger = ledger;
    }

    @PreAuthorize("#playerId == authentication.name or hasRole('ADMIN')")
    @GetMapping("/{playerId}")
    public WalletResponse get(@PathVariable String playerId) {
        return wallets.findById(playerId)
                .map(WalletResponse::from)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "no wallet for " + playerId));
    }

    @PutMapping("/{playerId}")
    @Transactional
    public WalletResponse setCoins(@PathVariable @Size(max = 64) String playerId,
                                   @Valid @RequestBody SetCoinsRequest request) {
        wallets.createIfAbsent(playerId);
        Wallet wallet = wallets.lockById(playerId).orElseThrow();
        wallet.setAvailable(request.available());
        return WalletResponse.from(wallet);
    }

    @PreAuthorize("#playerId == authentication.name or hasRole('ADMIN')")
    @GetMapping("/{playerId}/ledger")
    public List<LedgerResponse> ledger(@PathVariable String playerId) {
        return ledger.findByPlayerIdOrderByIdDesc(playerId, Limit.of(50)).stream()
                .map(e -> new LedgerResponse(e.getRefId(), e.getAvailableDelta(), e.getHeldDelta(), e.getReason(),
                        e.getAt()))
                .toList();
    }
}
