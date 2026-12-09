package ro.ticketing.platform.event;

import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

interface EventSectorPriceRepository extends JpaRepository<EventSectorPrice, UUID> {

    List<EventSectorPrice> findByEventId(UUID eventId);

    Optional<EventSectorPrice> findByEventIdAndSectorId(UUID eventId, UUID sectorId);

    void deleteByEventId(UUID eventId);
}
