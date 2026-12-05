package io.github.sanjayrawatt.loot.auth;

import io.github.sanjayrawatt.loot.auth.TokenIssuer.Token;
import io.github.sanjayrawatt.loot.security.LootSecurity;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.context.event.ApplicationReadyEvent;
import org.springframework.context.event.EventListener;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;

import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.Optional;
import java.util.Set;

@Service
public class AccountService {

    static final String ADMIN_ID = "admin";
    static final Set<String> RESERVED_IDS = Set.of(ADMIN_ID, "market-fees", "market", "system", "root");
    static final int MAX_PASSWORD_BYTES = 72;

    public static class PlayerIdTakenException extends RuntimeException {
        PlayerIdTakenException(String playerId) {
            super("player id " + playerId + " is not available");
        }
    }

    public static class InvalidCredentialsException extends RuntimeException {
        InvalidCredentialsException() {
            super("wrong player id or password");
        }
    }

    public static class InvalidPasswordException extends RuntimeException {
        InvalidPasswordException() {
            super("password must be at most " + MAX_PASSWORD_BYTES + " bytes");
        }
    }

    private static final Logger log = LoggerFactory.getLogger(AccountService.class);

    private final PlayerRepository players;
    private final PasswordEncoder passwordEncoder;
    private final TokenIssuer tokens;
    private final AuthProperties properties;
    private final String dummyHash;

    AccountService(PlayerRepository players, PasswordEncoder passwordEncoder, TokenIssuer tokens,
                   AuthProperties properties) {
        this.players = players;
        this.passwordEncoder = passwordEncoder;
        this.tokens = tokens;
        this.properties = properties;
        this.dummyHash = passwordEncoder.encode("not-a-real-password");
    }

    public Token signup(String playerId, String password) {
        if (tooLong(password)) {
            throw new InvalidPasswordException();
        }
        if (RESERVED_IDS.contains(playerId)
                || players.insertIfAbsent(playerId, passwordEncoder.encode(password), LootSecurity.PLAYER,
                Instant.now()) == 0) {
            throw new PlayerIdTakenException(playerId);
        }
        return tokens.issue(playerId, LootSecurity.PLAYER);
    }

    public Token login(String playerId, String password) {
        if (tooLong(password)) {
            throw new InvalidCredentialsException();
        }
        Optional<Player> player = players.findById(playerId);
        // Hash even for unknown ids, so response time does not reveal which player ids exist.
        String hash = player.map(Player::getPasswordHash).orElse(dummyHash);
        if (!passwordEncoder.matches(password, hash) || player.isEmpty()) {
            throw new InvalidCredentialsException();
        }
        return tokens.issue(playerId, player.get().getRole());
    }

    @EventListener(ApplicationReadyEvent.class)
    void createAdmin() {
        String password = properties.adminPassword();
        if (password == null || password.isBlank()) {
            log.info("ADMIN_PASSWORD not set, no admin account created");
            return;
        }
        if (players.insertIfAbsent(ADMIN_ID, passwordEncoder.encode(password), LootSecurity.ADMIN, Instant.now()) == 1) {
            log.info("Created admin account '{}'", ADMIN_ID);
        }
    }

    private static boolean tooLong(String password) {
        return password.getBytes(StandardCharsets.UTF_8).length > MAX_PASSWORD_BYTES;
    }
}
