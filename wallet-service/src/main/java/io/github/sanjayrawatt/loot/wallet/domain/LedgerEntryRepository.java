package io.github.sanjayrawatt.loot.wallet.domain;

import org.springframework.data.domain.Limit;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;

public interface LedgerEntryRepository extends JpaRepository<LedgerEntry, Long> {

    List<LedgerEntry> findByPlayerIdOrderByIdDesc(String playerId, Limit limit);
}
