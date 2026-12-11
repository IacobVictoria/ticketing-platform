package ro.ticketing.platform.venue;

import java.util.UUID;

/**
 * A sector as the venue module shows it to other modules (Sector itself stays package-private).
 * capacity is set only for STANDING sectors; a SEATED sector holds as many people as it has seats.
 */
public record SectorInfo(UUID sectorId, String name, SectorKind kind, Integer capacity) {
}
