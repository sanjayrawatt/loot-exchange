package io.github.sanjayrawatt.loot.item.service;

import io.github.sanjayrawatt.loot.contracts.ItemCommand;
import io.github.sanjayrawatt.loot.contracts.Topics;
import org.springframework.kafka.annotation.KafkaListener;
import org.springframework.stereotype.Component;
import tools.jackson.databind.json.JsonMapper;

@Component
class ItemCommandListener {

    private final ItemCommandHandler handler;
    private final JsonMapper json;

    ItemCommandListener(ItemCommandHandler handler, JsonMapper json) {
        this.handler = handler;
        this.json = json;
    }

    @KafkaListener(topics = Topics.ITEM_COMMANDS, groupId = "item-service")
    void onCommand(String payload) {
        handler.handle(json.readValue(payload, ItemCommand.class));
    }
}
