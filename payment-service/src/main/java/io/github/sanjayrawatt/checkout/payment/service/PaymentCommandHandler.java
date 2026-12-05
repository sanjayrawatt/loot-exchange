package io.github.sanjayrawatt.checkout.payment.service;

import io.github.sanjayrawatt.checkout.contracts.PaymentCommand;
import io.github.sanjayrawatt.checkout.contracts.PaymentCommand.ChargePayment;
import io.github.sanjayrawatt.checkout.contracts.PaymentCommand.RefundPayment;
import io.github.sanjayrawatt.checkout.contracts.PaymentReply;
import io.github.sanjayrawatt.checkout.contracts.PaymentReply.PaymentCharged;
import io.github.sanjayrawatt.checkout.contracts.PaymentReply.PaymentDeclined;
import io.github.sanjayrawatt.checkout.contracts.PaymentReply.PaymentRefunded;
import io.github.sanjayrawatt.checkout.contracts.Topics;
import io.github.sanjayrawatt.checkout.messaging.Inbox;
import io.github.sanjayrawatt.checkout.messaging.Outbox;
import io.github.sanjayrawatt.checkout.payment.domain.Payment;
import io.github.sanjayrawatt.checkout.payment.domain.PaymentRepository;
import io.github.sanjayrawatt.checkout.payment.domain.PaymentStatus;
import io.github.sanjayrawatt.checkout.payment.domain.Wallet;
import io.github.sanjayrawatt.checkout.payment.domain.WalletRepository;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Clock;
import java.time.Instant;
import java.util.Optional;
import java.util.UUID;

@Service
public class PaymentCommandHandler {

    private final Inbox inbox;
    private final Outbox outbox;
    private final WalletRepository wallets;
    private final PaymentRepository payments;
    private final Clock clock;

    public PaymentCommandHandler(Inbox inbox, Outbox outbox, WalletRepository wallets, PaymentRepository payments,
                                 Clock clock) {
        this.inbox = inbox;
        this.outbox = outbox;
        this.wallets = wallets;
        this.payments = payments;
        this.clock = clock;
    }

    @Transactional
    public void handle(PaymentCommand command) {
        if (!inbox.firstDelivery(command.messageId())) {
            return;
        }
        PaymentReply reply = switch (command) {
            case ChargePayment charge -> charge(charge);
            case RefundPayment refund -> refund(refund);
        };
        outbox.enqueue(Topics.PAYMENT_REPLIES, PaymentReply.class, reply);
    }

    private PaymentReply charge(ChargePayment command) {
        UUID orderId = command.orderId();
        Optional<Payment> existing = payments.findById(orderId);
        if (existing.isPresent()) {
            return replyFor(existing.get());
        }

        Instant now = clock.instant();
        Optional<Wallet> wallet = wallets.lockById(command.customerId());
        if (wallet.isEmpty()) {
            return declineAndSave(command, "no wallet for customer", now);
        }
        if (!wallet.get().canPay(command.amountPaise())) {
            return declineAndSave(command, "insufficient funds", now);
        }
        wallet.get().debit(command.amountPaise());
        Payment payment = payments.save(Payment.charged(orderId, command.customerId(), command.amountPaise(), now));
        return new PaymentCharged(UUID.randomUUID(), orderId, payment.getPaymentId());
    }

    private PaymentReply refund(RefundPayment command) {
        UUID orderId = command.orderId();
        Instant now = clock.instant();
        Optional<Payment> existing = payments.findById(orderId);
        if (existing.isEmpty()) {
            payments.save(Payment.refundedBeforeCharge(orderId, now));
        } else if (existing.get().getStatus() == PaymentStatus.CHARGED) {
            Payment payment = existing.get();
            Wallet wallet = wallets.lockById(payment.getCustomerId())
                    .orElseThrow(() -> new IllegalStateException("wallet vanished for " + payment.getCustomerId()));
            wallet.credit(payment.getAmountPaise());
            payment.markRefunded(now);
        }
        return new PaymentRefunded(UUID.randomUUID(), orderId);
    }

    private PaymentReply declineAndSave(ChargePayment command, String reason, Instant now) {
        payments.save(Payment.declined(command.orderId(), command.customerId(), command.amountPaise(), reason, now));
        return new PaymentDeclined(UUID.randomUUID(), command.orderId(), reason);
    }

    private static PaymentReply replyFor(Payment payment) {
        UUID orderId = payment.getOrderId();
        return switch (payment.getStatus()) {
            case CHARGED -> new PaymentCharged(UUID.randomUUID(), orderId, payment.getPaymentId());
            case DECLINED -> new PaymentDeclined(UUID.randomUUID(), orderId, payment.getReason());
            case REFUNDED -> new PaymentDeclined(UUID.randomUUID(), orderId, "order already refunded");
        };
    }
}
