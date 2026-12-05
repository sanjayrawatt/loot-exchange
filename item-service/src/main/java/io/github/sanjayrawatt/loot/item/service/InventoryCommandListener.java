package io.github.sanjayrawatt.loot.item.service;

import io.github.sanjayrawatt.loot.contracts.InventoryCommand;
import io.github.sanjayrawatt.loot.contracts.Topics;
import org.springframework.kafka.annotation.KafkaListener;
import org.springframework.stereotype.Component;
import tools.jackson.databind.json.JsonMapper;

@Component
class InventoryCommandListener {

    private final InventoryCommandHandler handler;
    private final JsonMapper json;

    InventoryCommandListener(InventoryCommandHandler handler, JsonMapper json) {
        this.handler = handler;
        this.json = json;
    }

    @KafkaListener(topics = Topics.INVENTORY_COMMANDS, groupId = "item-service")
    void onCommand(String payload) {
        handler.handle(json.readValue(payload, InventoryCommand.class));
    }
}
