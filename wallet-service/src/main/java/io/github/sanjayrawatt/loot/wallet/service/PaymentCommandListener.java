package io.github.sanjayrawatt.loot.wallet.service;

import io.github.sanjayrawatt.loot.contracts.PaymentCommand;
import io.github.sanjayrawatt.loot.contracts.Topics;
import org.springframework.kafka.annotation.KafkaListener;
import org.springframework.stereotype.Component;
import tools.jackson.databind.json.JsonMapper;

@Component
class PaymentCommandListener {

    private final PaymentCommandHandler handler;
    private final JsonMapper json;

    PaymentCommandListener(PaymentCommandHandler handler, JsonMapper json) {
        this.handler = handler;
        this.json = json;
    }

    @KafkaListener(topics = Topics.PAYMENT_COMMANDS, groupId = "wallet-service")
    void onCommand(String payload) {
        handler.handle(json.readValue(payload, PaymentCommand.class));
    }
}
