package io.github.sanjayrawatt.checkout.messaging;

import io.github.sanjayrawatt.checkout.contracts.Topics;
import org.apache.kafka.clients.admin.NewTopic;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.kafka.config.TopicBuilder;
import org.springframework.kafka.core.KafkaAdmin;
import org.springframework.scheduling.annotation.EnableScheduling;

@Configuration(proxyBeanMethods = false)
@EnableScheduling
public class MessagingConfig {

    @Bean
    KafkaAdmin.NewTopics checkoutTopics() {
        return new KafkaAdmin.NewTopics(
                topic(Topics.INVENTORY_COMMANDS),
                topic(Topics.INVENTORY_REPLIES),
                topic(Topics.PAYMENT_COMMANDS),
                topic(Topics.PAYMENT_REPLIES));
    }

    private static NewTopic topic(String name) {
        return TopicBuilder.name(name).partitions(3).replicas(1).build();
    }
}
