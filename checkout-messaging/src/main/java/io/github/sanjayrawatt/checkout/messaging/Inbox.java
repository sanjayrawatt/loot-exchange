package io.github.sanjayrawatt.checkout.messaging;

import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import java.time.Clock;
import java.util.UUID;

@Component
public class Inbox {

    private final ProcessedMessageRepository repository;
    private final Clock clock;

    public Inbox(ProcessedMessageRepository repository, Clock clock) {
        this.repository = repository;
        this.clock = clock;
    }

    @Transactional(propagation = Propagation.MANDATORY)
    public boolean firstDelivery(UUID messageId) {
        return repository.insertIfAbsent(messageId, clock.instant()) == 1;
    }
}
