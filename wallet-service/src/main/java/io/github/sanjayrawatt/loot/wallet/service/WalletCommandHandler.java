package io.github.sanjayrawatt.loot.wallet.service;

import io.github.sanjayrawatt.loot.contracts.Topics;
import io.github.sanjayrawatt.loot.contracts.WalletCommand;
import io.github.sanjayrawatt.loot.contracts.WalletCommand.CaptureHold;
import io.github.sanjayrawatt.loot.contracts.WalletCommand.HoldFunds;
import io.github.sanjayrawatt.loot.contracts.WalletCommand.ReleaseHold;
import io.github.sanjayrawatt.loot.contracts.WalletReply;
import io.github.sanjayrawatt.loot.contracts.WalletReply.CaptureRejected;
import io.github.sanjayrawatt.loot.contracts.WalletReply.FundsHeld;
import io.github.sanjayrawatt.loot.contracts.WalletReply.HoldCaptured;
import io.github.sanjayrawatt.loot.contracts.WalletReply.HoldRejected;
import io.github.sanjayrawatt.loot.contracts.WalletReply.HoldReleased;
import io.github.sanjayrawatt.loot.messaging.Inbox;
import io.github.sanjayrawatt.loot.messaging.Outbox;
import io.github.sanjayrawatt.loot.wallet.domain.Hold;
import io.github.sanjayrawatt.loot.wallet.domain.HoldRepository;
import io.github.sanjayrawatt.loot.wallet.domain.HoldStatus;
import io.github.sanjayrawatt.loot.wallet.domain.LedgerEntry;
import io.github.sanjayrawatt.loot.wallet.domain.LedgerEntryRepository;
import io.github.sanjayrawatt.loot.wallet.domain.Wallet;
import io.github.sanjayrawatt.loot.wallet.domain.WalletRepository;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Clock;
import java.time.Instant;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.function.Function;
import java.util.stream.Collectors;

@Service
public class WalletCommandHandler {

    private final Inbox inbox;
    private final Outbox outbox;
    private final WalletRepository wallets;
    private final HoldRepository holds;
    private final LedgerEntryRepository ledger;
    private final Clock clock;

    public WalletCommandHandler(Inbox inbox, Outbox outbox, WalletRepository wallets, HoldRepository holds,
                                LedgerEntryRepository ledger, Clock clock) {
        this.inbox = inbox;
        this.outbox = outbox;
        this.wallets = wallets;
        this.holds = holds;
        this.ledger = ledger;
        this.clock = clock;
    }

    @Transactional
    public void handle(WalletCommand command) {
        if (!inbox.firstDelivery(command.messageId())) {
            return;
        }
        WalletReply reply = switch (command) {
            case HoldFunds hold -> hold(hold);
            case ReleaseHold release -> release(release);
            case CaptureHold capture -> capture(capture);
        };
        outbox.enqueue(Topics.WALLET_REPLIES, WalletReply.class, reply);
    }

    private WalletReply hold(HoldFunds command) {
        UUID holdId = command.sagaId();
        Optional<Hold> existing = holds.lockById(holdId);
        if (existing.isPresent()) {
            return switch (existing.get().getStatus()) {
                case HELD, CAPTURED -> new FundsHeld(UUID.randomUUID(), holdId);
                case REJECTED -> new HoldRejected(UUID.randomUUID(), holdId, existing.get().getReason());
                case RELEASED -> new HoldRejected(UUID.randomUUID(), holdId, "order already cancelled");
            };
        }
        Instant now = clock.instant();
        Optional<Wallet> wallet = wallets.lockById(command.playerId());
        if (wallet.isEmpty() || !wallet.get().canHold(command.amount())) {
            String reason = wallet.isEmpty() ? "no wallet for player" : "not enough coins";
            holds.save(Hold.rejected(holdId, command.playerId(), command.amount(), reason, now));
            return new HoldRejected(UUID.randomUUID(), holdId, reason);
        }
        wallet.get().hold(command.amount());
        holds.save(Hold.held(holdId, command.playerId(), command.amount(), now));
        ledger.save(new LedgerEntry(holdId, command.playerId(), -command.amount(), command.amount(), "HOLD", now));
        return new FundsHeld(UUID.randomUUID(), holdId);
    }

    private WalletReply release(ReleaseHold command) {
        UUID holdId = command.sagaId();
        Instant now = clock.instant();
        Optional<Hold> existing = holds.lockById(holdId);
        if (existing.isEmpty()) {
            holds.save(Hold.releasedBeforeHold(holdId, now));
        } else if (existing.get().getStatus() == HoldStatus.HELD) {
            Hold hold = existing.get();
            wallets.lockById(hold.getPlayerId()).orElseThrow().release(hold.getAmount());
            hold.markReleased(now);
            ledger.save(new LedgerEntry(holdId, hold.getPlayerId(), hold.getAmount(), -hold.getAmount(), "RELEASE", now));
        }
        return new HoldReleased(UUID.randomUUID(), holdId);
    }

    private WalletReply capture(CaptureHold command) {
        UUID tradeId = command.sagaId();
        Optional<Hold> found = holds.lockById(command.holdId());
        if (found.isEmpty()) {
            return new CaptureRejected(UUID.randomUUID(), tradeId, "unknown hold");
        }
        Hold hold = found.get();
        if (hold.getStatus() == HoldStatus.CAPTURED && tradeId.equals(hold.getTradeId())) {
            return new HoldCaptured(UUID.randomUUID(), tradeId);
        }
        if (hold.getStatus() != HoldStatus.HELD) {
            return new CaptureRejected(UUID.randomUUID(), tradeId, "hold is " + hold.getStatus());
        }
        if (command.price() > hold.getAmount() || command.fee() < 0 || command.fee() > command.price()) {
            return new CaptureRejected(UUID.randomUUID(), tradeId, "price or fee outside the hold");
        }

        String buyer = hold.getPlayerId();
        String seller = command.sellerId();
        wallets.createIfAbsent(seller);
        wallets.createIfAbsent(Wallet.MARKET_FEES);
        Map<String, Wallet> locked = wallets.lockAllInIdOrder(Set.of(buyer, seller, Wallet.MARKET_FEES)).stream()
                .collect(Collectors.toMap(Wallet::getPlayerId, Function.identity()));

        long refund = hold.getAmount() - command.price();
        long proceeds = command.price() - command.fee();
        locked.get(buyer).spendHeld(hold.getAmount(), command.price());
        locked.get(seller).credit(proceeds);
        locked.get(Wallet.MARKET_FEES).credit(command.fee());
        hold.markCaptured(tradeId, clock.instant());

        Instant now = clock.instant();
        ledger.save(new LedgerEntry(tradeId, buyer, refund, -hold.getAmount(), "CAPTURE_BUYER", now));
        ledger.save(new LedgerEntry(tradeId, seller, proceeds, 0, "CAPTURE_SELLER", now));
        ledger.save(new LedgerEntry(tradeId, Wallet.MARKET_FEES, command.fee(), 0, "CAPTURE_FEE", now));
        return new HoldCaptured(UUID.randomUUID(), tradeId);
    }
}
