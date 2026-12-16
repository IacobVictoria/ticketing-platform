package ro.ticketing.booking.queue;

import jakarta.validation.Valid;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.UUID;

/** Both routes need a logged-in user (the default rule in SecurityConfiguration). */
@RestController
class QueueController {

    private final QueueService queueService;

    QueueController(QueueService queueService) {
        this.queueService = queueService;
    }

    /** POST /api/queue {eventId}: join the queue (or get the place you already have). Always 200. */
    @PostMapping("/api/queue")
    QueueStatusResponse join(@Valid @RequestBody JoinQueueRequest request, @AuthenticationPrincipal Jwt jwt) {
        return queueService.join(UUID.fromString(jwt.getSubject()), request.eventId());
    }

    /** GET /api/queue?eventId=...: the queue page asks this every few seconds. */
    @GetMapping("/api/queue")
    QueueStatusResponse status(@RequestParam UUID eventId, @AuthenticationPrincipal Jwt jwt) {
        return queueService.status(UUID.fromString(jwt.getSubject()), eventId);
    }
}
