package io.github.sanjayrawatt.loot.item;

import io.github.sanjayrawatt.loot.security.LootSecurity;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.http.HttpMethod;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.web.SecurityFilterChain;

@Configuration(proxyBeanMethods = false)
class SecurityConfig {

    @Bean
    SecurityFilterChain securityFilterChain(HttpSecurity http) throws Exception {
        return LootSecurity.resourceServer(http, rules -> rules
                .requestMatchers(HttpMethod.GET, "/item-types").permitAll()
                .requestMatchers(HttpMethod.PUT, "/item-types/*").hasRole(LootSecurity.ADMIN)
                .requestMatchers(HttpMethod.POST, "/items").hasRole(LootSecurity.ADMIN));
    }
}
