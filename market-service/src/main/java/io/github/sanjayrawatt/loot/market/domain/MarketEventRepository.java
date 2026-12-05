package io.github.sanjayrawatt.loot.market.domain;

import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;
import java.util.UUID;

public interface MarketEventRepository extends JpaRepository<MarketEvent, Long> {

    List<MarketEvent> findBySubjectIdOrderByIdAsc(UUID subjectId);
}
