package io.github.sanjayrawatt.checkout.inventory;

import org.springframework.boot.persistence.autoconfigure.EntityScan;
import org.springframework.context.annotation.Configuration;
import org.springframework.data.jpa.repository.config.EnableJpaRepositories;

@Configuration(proxyBeanMethods = false)
@EntityScan("io.github.sanjayrawatt.checkout")
@EnableJpaRepositories("io.github.sanjayrawatt.checkout")
class PersistenceConfig {
}
