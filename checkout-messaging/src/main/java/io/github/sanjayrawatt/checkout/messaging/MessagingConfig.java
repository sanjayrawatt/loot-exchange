package io.github.sanjayrawatt.checkout.messaging;

import io.github.sanjayrawatt.checkout.contracts.Topics;
import org.apache.kafka.clients.admin.NewTopic;
import org.apache.kafka.common.TopicPartition;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.kafka.config.TopicBuilder;
import org.springframework.kafka.core.KafkaAdmin;
import org.springframework.kafka.core.KafkaTemplate;
import org.springframework.kafka.listener.DeadLetterPublishingRecoverer;
import org.springframework.kafka.listener.DefaultErrorHandler;
import org.springframework.scheduling.annotation.EnableScheduling;
import org.springframework.util.backoff.FixedBackOff;
import tools.jackson.core.JacksonException;

import java.util.ArrayList;
import java.util.List;

@Configuration(proxyBeanMethods = false)
@EnableScheduling
public class MessagingConfig {

    public static final String DLT_SUFFIX = ".DLT";

    private static final List<String> TOPICS = List.of(
            Topics.INVENTORY_COMMANDS, Topics.INVENTORY_REPLIES, Topics.PAYMENT_COMMANDS, Topics.PAYMENT_REPLIES);

    @Bean
    KafkaAdmin.NewTopics checkoutTopics() {
        List<NewTopic> topics = new ArrayList<>();
        for (String name : TOPICS) {
            topics.add(topic(name));
            topics.add(topic(name + DLT_SUFFIX));
        }
        return new KafkaAdmin.NewTopics(topics.toArray(NewTopic[]::new));
    }

    @Bean
    DefaultErrorHandler kafkaErrorHandler(KafkaTemplate<String, String> template) {
        var recoverer = new DeadLetterPublishingRecoverer(template,
                (record, ex) -> new TopicPartition(record.topic() + DLT_SUFFIX, record.partition()));
        var handler = new DefaultErrorHandler(recoverer, new FixedBackOff(500L, 3));
        handler.addNotRetryableExceptions(JacksonException.class);
        return handler;
    }

    private static NewTopic topic(String name) {
        return TopicBuilder.name(name).partitions(3).replicas(1).build();
    }
}
