package io.github.sanjayrawatt.loot.market.domain;

import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;
import java.util.UUID;

public interface OfferLegRepository extends JpaRepository<OfferLeg, UUID> {

    List<OfferLeg> findByOfferId(UUID offerId);
}
