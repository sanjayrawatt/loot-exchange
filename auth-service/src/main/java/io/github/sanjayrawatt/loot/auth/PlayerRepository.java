package io.github.sanjayrawatt.loot.auth;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;

public interface PlayerRepository extends JpaRepository<Player, String> {

    @Modifying
    @Transactional
    @Query(value = """
            INSERT INTO players (player_id, password_hash, role, created_at)
            VALUES (:playerId, :passwordHash, :role, :createdAt)
            ON CONFLICT (player_id) DO NOTHING
            """, nativeQuery = true)
    int insertIfAbsent(String playerId, String passwordHash, String role, Instant createdAt);
}
