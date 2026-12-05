package io.github.sanjayrawatt.loot.wallet;

import io.github.sanjayrawatt.loot.security.LootSecurity;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.http.HttpMethod;
import org.springframework.security.config.annotation.method.configuration.EnableMethodSecurity;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.web.SecurityFilterChain;

@Configuration(proxyBeanMethods = false)
@EnableMethodSecurity
class SecurityConfig {

    @Bean
    SecurityFilterChain securityFilterChain(HttpSecurity http) throws Exception {
        return LootSecurity.resourceServer(http, rules -> rules
                .requestMatchers(HttpMethod.PUT, "/wallets/*").hasRole(LootSecurity.ADMIN));
    }
}
