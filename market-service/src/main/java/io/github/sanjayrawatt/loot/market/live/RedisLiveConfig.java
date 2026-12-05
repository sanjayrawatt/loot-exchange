package io.github.sanjayrawatt.loot.market.live;

import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.data.redis.connection.RedisConnectionFactory;
import org.springframework.data.redis.listener.ChannelTopic;
import org.springframework.data.redis.listener.RedisMessageListenerContainer;

import java.nio.charset.StandardCharsets;

@Configuration(proxyBeanMethods = false)
class RedisLiveConfig {

    @Bean
    RedisMessageListenerContainer marketChangeListener(RedisConnectionFactory connections, LiveMarketHub hub) {
        RedisMessageListenerContainer container = new RedisMessageListenerContainer();
        container.setConnectionFactory(connections);
        container.addMessageListener(
                (message, pattern) -> hub.onChange(new String(message.getBody(), StandardCharsets.UTF_8)),
                new ChannelTopic(MarketChangeNotifier.CHANNEL));
        return container;
    }
}
