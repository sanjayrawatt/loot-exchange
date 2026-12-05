package io.github.sanjayrawatt.loot.wallet.domain;

import jakarta.persistence.LockModeType;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;

import java.util.Collection;
import java.util.List;
import java.util.Optional;

public interface WalletRepository extends JpaRepository<Wallet, String> {

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select w from Wallet w where w.playerId = :playerId")
    Optional<Wallet> lockById(String playerId);

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select w from Wallet w where w.playerId in :playerIds order by w.playerId")
    List<Wallet> lockAllInIdOrder(Collection<String> playerIds);

    @Modifying
    @Query(value = "INSERT INTO wallets (player_id, available, held) VALUES (:playerId, 0, 0) ON CONFLICT DO NOTHING",
            nativeQuery = true)
    void createIfAbsent(String playerId);
}
