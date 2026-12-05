package io.github.sanjayrawatt.loot.market.domain;

import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

public interface OfferReservationRepository extends JpaRepository<OfferReservation, UUID> {

    List<OfferReservation> findByOfferId(UUID offerId);

    Optional<OfferReservation> findByOfferIdAndItemId(UUID offerId, UUID itemId);
}
