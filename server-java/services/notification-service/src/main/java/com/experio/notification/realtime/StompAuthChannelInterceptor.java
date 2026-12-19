package com.experio.notification.realtime;

import org.springframework.messaging.Message;
import org.springframework.messaging.MessageChannel;
import org.springframework.messaging.simp.stomp.StompCommand;
import org.springframework.messaging.simp.stomp.StompHeaderAccessor;
import org.springframework.messaging.support.ChannelInterceptor;
import org.springframework.messaging.support.MessageHeaderAccessor;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.authentication.AuthenticationCredentialsNotFoundException;
import org.springframework.security.authentication.BadCredentialsException;
import org.springframework.security.authentication.CredentialsExpiredException;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.security.oauth2.jwt.JwtDecoder;
import org.springframework.security.oauth2.jwt.JwtException;
import org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationToken;
import org.springframework.stereotype.Component;

import java.time.Clock;
import java.time.Instant;

/**
 * Authentication and authorization for STOMP frames (runs before any frame reaches the broker).
 * <p>
 * Why the token goes in the STOMP CONNECT frame: browsers cannot add an {@code Authorization} header
 * to the WebSocket handshake, and a token in the URL ({@code /ws?token=...}) ends up in access logs and
 * proxies. So the handshake itself is anonymous, and the first STOMP frame must carry
 * {@code Authorization: Bearer <access token>}; the same access token, verified the same way as REST.
 * <ul>
 *   <li>CONNECT: verify the token; the user becomes the session's principal for its whole lifetime.</li>
 *   <li>SUBSCRIBE: only the user's own queues (see {@link UserQueues}). Without this allowlist anyone
 *       could subscribe to {@code /queue/notifications-user<someone else's session>} directly.</li>
 *   <li>SEND: rejected; clients only listen. Reads go through the REST API.</li>
 * </ul>
 * Any exception here becomes a STOMP ERROR frame and Spring closes the connection.
 */
@Component
class StompAuthChannelInterceptor implements ChannelInterceptor {

    private static final String BEARER_PREFIX = "Bearer ";

    private final JwtDecoder jwtDecoder;
    private final Clock clock;

    StompAuthChannelInterceptor(JwtDecoder jwtDecoder, Clock clock) {
        this.jwtDecoder = jwtDecoder;
        this.clock = clock;
    }

    @Override
    public Message<?> preSend(Message<?> message, MessageChannel channel) {
        StompHeaderAccessor accessor = MessageHeaderAccessor.getAccessor(message, StompHeaderAccessor.class);
        if (accessor == null || accessor.getCommand() == null) {
            return message; // heartbeats
        }
        switch (accessor.getCommand()) {
            case CONNECT, STOMP -> accessor.setUser(authenticate(accessor));
            case SUBSCRIBE -> authorizeSubscribe(accessor);
            case SEND -> throw new AccessDeniedException("Clients cannot send messages");
            default -> {
                // UNSUBSCRIBE, DISCONNECT: always allowed
            }
        }
        return message;
    }

    private JwtAuthenticationToken authenticate(StompHeaderAccessor accessor) {
        String header = accessor.getFirstNativeHeader("Authorization");
        if (header == null || !header.startsWith(BEARER_PREFIX)) {
            throw new AuthenticationCredentialsNotFoundException("Missing bearer token");
        }
        try {
            Jwt jwt = jwtDecoder.decode(header.substring(BEARER_PREFIX.length()));
            // getName() is the "sub" claim: the user id that convertAndSendToUser targets
            return new JwtAuthenticationToken(jwt);
        }
        catch (JwtException ex) {
            // The decoder's message ("Jwt expired at ...") stays in the server log, not in the ERROR frame
            throw new BadCredentialsException("Invalid access token", ex);
        }
    }

    private void authorizeSubscribe(StompHeaderAccessor accessor) {
        if (!(accessor.getUser() instanceof JwtAuthenticationToken user)) {
            throw new AuthenticationCredentialsNotFoundException("Not connected");
        }
        // The token was valid at CONNECT; re-check expiry on every new subscription, so an old
        // connection cannot keep acting on an access token that has expired since
        Instant expiresAt = user.getToken().getExpiresAt();
        if (expiresAt != null && !expiresAt.isAfter(clock.instant())) {
            throw new CredentialsExpiredException("Access token expired");
        }
        String destination = accessor.getDestination();
        // Null check first: Set.of(...).contains(null) throws instead of returning false
        if (destination == null || !UserQueues.SUBSCRIBABLE.contains(destination)) {
            throw new AccessDeniedException("Cannot subscribe to " + destination);
        }
    }
}
