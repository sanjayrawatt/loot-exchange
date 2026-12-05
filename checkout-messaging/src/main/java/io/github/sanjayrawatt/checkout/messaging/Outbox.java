package io.github.sanjayrawatt.checkout.messaging;

import io.github.sanjayrawatt.checkout.contracts.Message;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;
import tools.jackson.databind.json.JsonMapper;

import java.time.Clock;

@Component
public class Outbox {

    private final OutboxRepository repository;
    private final JsonMapper json;
    private final Clock clock;

    public Outbox(OutboxRepository repository, JsonMapper json, Clock clock) {
        this.repository = repository;
        this.json = json;
        this.clock = clock;
    }

    @Transactional(propagation = Propagation.MANDATORY)
    public <T extends Message> void enqueue(String topic, Class<T> contract, T message) {
        String payload = json.writerFor(contract).writeValueAsString(message);
        repository.save(new OutboxMessage(message.messageId(), topic, message.orderId().toString(),
                payload, clock.instant()));
    }
}
