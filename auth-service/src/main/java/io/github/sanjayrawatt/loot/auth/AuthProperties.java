package io.github.sanjayrawatt.loot.auth;

import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.core.io.Resource;

import java.time.Duration;

@ConfigurationProperties("auth")
public record AuthProperties(String issuer, Duration tokenTtl, Resource privateKeyLocation,
                             boolean createKeyIfMissing, String adminPassword) {
}
