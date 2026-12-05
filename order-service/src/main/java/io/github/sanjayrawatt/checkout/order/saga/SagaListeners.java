package io.github.sanjayrawatt.checkout.order.saga;

import io.github.sanjayrawatt.checkout.contracts.InventoryReply;
import io.github.sanjayrawatt.checkout.contracts.PaymentReply;
import io.github.sanjayrawatt.checkout.contracts.Topics;
import org.springframework.kafka.annotation.KafkaListener;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;
import tools.jackson.databind.json.JsonMapper;

@Component
class SagaListeners {

    private final OrderSagaService sagaService;
    private final JsonMapper json;

    SagaListeners(OrderSagaService sagaService, JsonMapper json) {
        this.sagaService = sagaService;
        this.json = json;
    }

    @KafkaListener(topics = Topics.INVENTORY_REPLIES, groupId = "order-service")
    void onInventoryReply(String payload) {
        sagaService.onInventoryReply(json.readValue(payload, InventoryReply.class));
    }

    @KafkaListener(topics = Topics.PAYMENT_REPLIES, groupId = "order-service")
    void onPaymentReply(String payload) {
        sagaService.onPaymentReply(json.readValue(payload, PaymentReply.class));
    }

    @Scheduled(fixedDelayString = "${saga.deadline-scan-interval:1s}")
    void scanDeadlines() {
        int processed;
        do {
            processed = sagaService.processDeadlines();
        } while (processed > 0);
    }
}
