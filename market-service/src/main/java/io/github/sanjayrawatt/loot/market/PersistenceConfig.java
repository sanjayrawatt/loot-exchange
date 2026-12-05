package io.github.sanjayrawatt.loot.market;

import org.springframework.boot.persistence.autoconfigure.EntityScan;
import org.springframework.context.annotation.Configuration;
import org.springframework.data.jpa.repository.config.EnableJpaRepositories;

@Configuration(proxyBeanMethods = false)
@EntityScan("io.github.sanjayrawatt.loot")
@EnableJpaRepositories("io.github.sanjayrawatt.loot")
class PersistenceConfig {
}
