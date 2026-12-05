package io.github.sanjayrawatt.loot.wallet.service;

import io.github.sanjayrawatt.loot.contracts.Topics;
import io.github.sanjayrawatt.loot.contracts.WalletCommand;
import org.springframework.kafka.annotation.KafkaListener;
import org.springframework.stereotype.Component;
import tools.jackson.databind.json.JsonMapper;

@Component
class WalletCommandListener {

    private final WalletCommandHandler handler;
    private final JsonMapper json;

    WalletCommandListener(WalletCommandHandler handler, JsonMapper json) {
        this.handler = handler;
        this.json = json;
    }

    @KafkaListener(topics = Topics.WALLET_COMMANDS, groupId = "wallet-service")
    void onCommand(String payload) {
        handler.handle(json.readValue(payload, WalletCommand.class));
    }
}
