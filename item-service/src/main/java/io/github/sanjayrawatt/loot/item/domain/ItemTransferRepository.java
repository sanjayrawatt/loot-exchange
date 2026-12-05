package io.github.sanjayrawatt.loot.item.domain;

import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;
import java.util.UUID;

public interface ItemTransferRepository extends JpaRepository<ItemTransfer, Long> {

    boolean existsByTradeId(UUID tradeId);

    List<ItemTransfer> findByItemIdOrderByIdAsc(UUID itemId);
}
