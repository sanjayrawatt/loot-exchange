package io.github.sanjayrawatt.checkout.order.saga;

import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

@Configuration(proxyBeanMethods = false)
@EnableConfigurationProperties(SagaProperties.class)
class SagaConfig {

    @Bean
    CheckoutSaga checkoutSaga(SagaProperties properties) {
        return new CheckoutSaga(properties);
    }
}
