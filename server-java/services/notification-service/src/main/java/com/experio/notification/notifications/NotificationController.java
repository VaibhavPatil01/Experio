package com.experio.notification.notifications;

import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.Size;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.UUID;

/**
 * The caller's own notifications. The recipient always comes from the verified token's {@code sub},
 * never from the URL or the body, so nobody can read someone else's inbox.
 */
@RestController
@RequestMapping("/api/{version}/notifications")
class NotificationController {

    private final NotificationService service;

    NotificationController(NotificationService service) {
        this.service = service;
    }

    @GetMapping(version = "1")
    NotificationPage list(@AuthenticationPrincipal Jwt jwt,
                          @RequestParam(defaultValue = "false") boolean unreadOnly,
                          @RequestParam(required = false) @Min(1) @Max(50) Integer limit,
                          @RequestParam(required = false) @Size(max = 200) String cursor) {
        return service.list(userId(jwt), unreadOnly, limit, cursor);
    }

    /** For the bell badge; cheap thanks to the partial "unread" index. */
    @GetMapping(path = "/unread-count", version = "1")
    UnreadCount unreadCount(@AuthenticationPrincipal Jwt jwt) {
        return new UnreadCount(service.unreadCount(userId(jwt)));
    }

    /** PUT because it is idempotent: marking a read notification as read again changes nothing. */
    @PutMapping(path = "/{id}/read", version = "1")
    ResponseEntity<Void> markRead(@AuthenticationPrincipal Jwt jwt, @PathVariable UUID id) {
        service.markRead(id, userId(jwt));
        return ResponseEntity.noContent().build();
    }

    @DeleteMapping(path = "/{id}", version = "1")
    ResponseEntity<Void> delete(@AuthenticationPrincipal Jwt jwt, @PathVariable UUID id) {
        service.delete(id, userId(jwt));
        return ResponseEntity.noContent().build();
    }

    @PutMapping(path = "/read-all", version = "1")
    ResponseEntity<Void> markAllRead(@AuthenticationPrincipal Jwt jwt) {
        service.markAllRead(userId(jwt));
        return ResponseEntity.noContent().build();
    }

    private static UUID userId(Jwt jwt) {
        return UUID.fromString(jwt.getSubject());
    }
}
