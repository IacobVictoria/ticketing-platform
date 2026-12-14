package ro.ticketing.booking.reservation;

import java.util.UUID;

/**
 * How many tickets of one standing sector are taken right now. The frontend shows capacity - taken as
 * "X tickets left". Also built directly by the JPQL query ("select new ...TakenStandingTickets(...)").
 */
record TakenStandingTickets(UUID sectorId, long taken) {
}
