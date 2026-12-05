package io.github.sanjayrawatt.checkout.payment.api;

import io.github.sanjayrawatt.checkout.payment.domain.Wallet;
import io.github.sanjayrawatt.checkout.payment.domain.WalletRepository;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.PositiveOrZero;
import jakarta.validation.constraints.Size;
import org.springframework.http.HttpStatus;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.server.ResponseStatusException;

@RestController
@RequestMapping("/wallets")
public class WalletController {

    public record BalanceRequest(@NotNull @PositiveOrZero @Max(1_00_00_000_00L) Long balancePaise) {}

    public record WalletResponse(String customerId, long balancePaise) {
        static WalletResponse from(Wallet w) {
            return new WalletResponse(w.getCustomerId(), w.getBalancePaise());
        }
    }

    private final WalletRepository wallets;

    public WalletController(WalletRepository wallets) {
        this.wallets = wallets;
    }

    @GetMapping("/{customerId}")
    public WalletResponse get(@PathVariable String customerId) {
        return wallets.findById(customerId)
                .map(WalletResponse::from)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "no wallet for " + customerId));
    }

    @PutMapping("/{customerId}")
    @Transactional
    public WalletResponse setBalance(@PathVariable @Size(max = 64) String customerId,
                                     @Valid @RequestBody BalanceRequest request) {
        Wallet wallet = wallets.lockById(customerId)
                .orElseGet(() -> wallets.save(new Wallet(customerId, 0)));
        wallet.setBalance(request.balancePaise());
        return WalletResponse.from(wallet);
    }
}
