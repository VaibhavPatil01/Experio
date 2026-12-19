package com.experio.notification.realtime;

import org.junit.jupiter.api.Test;
import org.springframework.messaging.Message;
import org.springframework.messaging.MessageDeliveryException;
import org.springframework.messaging.simp.SimpMessageHeaderAccessor;
import org.springframework.messaging.simp.stomp.StompCommand;
import org.springframework.messaging.simp.stomp.StompHeaderAccessor;
import org.springframework.messaging.support.MessageBuilder;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.authentication.AuthenticationCredentialsNotFoundException;
import org.springframework.security.authentication.BadCredentialsException;
import org.springframework.security.authentication.CredentialsExpiredException;
import org.springframework.security.oauth2.jwt.BadJwtException;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.security.oauth2.jwt.JwtDecoder;
import org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationToken;

import java.security.Principal;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.UUID;
import java.util.function.Consumer;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class StompAuthChannelInterceptorTest {

    private static final Instant NOW = Instant.parse("2026-12-19T10:00:00Z");
    private static final UUID USER = UUID.randomUUID();

    private final JwtDecoder decoder = token -> {
        if (token.equals("good")) {
            return jwtExpiringAt(NOW.plus(Duration.ofMinutes(10)));
        }
        throw new BadJwtException("Jwt expired at 2026-12-19T09:00:00Z");
    };
    private final StompAuthChannelInterceptor interceptor =
            new StompAuthChannelInterceptor(decoder, Clock.fixed(NOW, ZoneOffset.UTC));

    @Test
    void connect_withAValidBearerToken_makesTheTokenSubjectTheSessionUser() {
        Message<byte[]> connect = frame(StompCommand.CONNECT, a -> a.addNativeHeader("Authorization", "Bearer good"));

        interceptor.preSend(connect, null);

        Principal user = SimpMessageHeaderAccessor.getUser(connect.getHeaders());
        assertThat(user).isInstanceOf(JwtAuthenticationToken.class);
        assertThat(user.getName()).isEqualTo(USER.toString());
    }

    @Test
    void connect_withoutABearerToken_isUnauthenticated() {
        assertThatThrownBy(() -> interceptor.preSend(frame(StompCommand.CONNECT, a -> { }), null))
                .isInstanceOf(AuthenticationCredentialsNotFoundException.class);
        assertThatThrownBy(() -> interceptor.preSend(
                frame(StompCommand.CONNECT, a -> a.addNativeHeader("Authorization", "Basic dXNlcjpwYXNz")), null))
                .isInstanceOf(AuthenticationCredentialsNotFoundException.class);
    }

    @Test
    void connect_withABadToken_isUnauthenticated_withoutLeakingWhy() {
        assertThatThrownBy(() -> interceptor.preSend(
                frame(StompCommand.CONNECT, a -> a.addNativeHeader("Authorization", "Bearer forged")), null))
                .isInstanceOf(BadCredentialsException.class)
                .hasMessage("Invalid access token");
    }

    @Test
    void subscribe_isAllowedOnlyToTheUsersOwnQueues() {
        JwtAuthenticationToken user = new JwtAuthenticationToken(jwtExpiringAt(NOW.plusSeconds(60)));

        for (String allowed : UserQueues.SUBSCRIBABLE) {
            Message<byte[]> subscribe = subscribe(user, allowed);
            assertThat(interceptor.preSend(subscribe, null)).isSameAs(subscribe);
        }
        for (String denied : new String[] {"/queue/notifications-userabc123", "/topic/anything", "/queue/notifications", null}) {
            assertThatThrownBy(() -> interceptor.preSend(subscribe(user, denied), null))
                    .as(denied)
                    .isInstanceOf(AccessDeniedException.class);
        }
    }

    @Test
    void subscribe_afterTheAccessTokenExpired_isUnauthenticated() {
        JwtAuthenticationToken user = new JwtAuthenticationToken(jwtExpiringAt(NOW.minusSeconds(1)));

        assertThatThrownBy(() -> interceptor.preSend(subscribe(user, "/user/queue/notifications"), null))
                .isInstanceOf(CredentialsExpiredException.class);
    }

    @Test
    void subscribe_withoutAConnectedUser_isUnauthenticated() {
        assertThatThrownBy(() -> interceptor.preSend(subscribe(null, "/user/queue/notifications"), null))
                .isInstanceOf(AuthenticationCredentialsNotFoundException.class);
    }

    @Test
    void send_isAlwaysDenied() {
        assertThatThrownBy(() -> interceptor.preSend(frame(StompCommand.SEND, a -> a.setDestination("/queue/x")), null))
                .isInstanceOf(AccessDeniedException.class);
    }

    @Test
    void errorFrames_carryAStableCode_wrappedOrNot() {
        Message<byte[]> anyMessage = frame(StompCommand.SUBSCRIBE, a -> { });

        assertThat(StompErrorHandler.codeFor(new MessageDeliveryException(anyMessage, "Failed to send",
                new BadCredentialsException("x")))).isEqualTo(StompErrorHandler.UNAUTHORIZED);
        assertThat(StompErrorHandler.codeFor(new CredentialsExpiredException("x"))).isEqualTo(StompErrorHandler.UNAUTHORIZED);
        assertThat(StompErrorHandler.codeFor(new MessageDeliveryException(anyMessage, "Failed to send",
                new AccessDeniedException("x")))).isEqualTo(StompErrorHandler.FORBIDDEN);
        assertThat(StompErrorHandler.codeFor(new IllegalStateException("boom"))).isEqualTo(StompErrorHandler.INTERNAL_ERROR);
    }

    // ---------------------------------------------------------------- helpers

    private static Message<byte[]> subscribe(JwtAuthenticationToken user, String destination) {
        return frame(StompCommand.SUBSCRIBE, a -> {
            a.setUser(user);
            a.setDestination(destination);
        });
    }

    private static Message<byte[]> frame(StompCommand command, Consumer<StompHeaderAccessor> customizer) {
        StompHeaderAccessor accessor = StompHeaderAccessor.create(command);
        customizer.accept(accessor);
        accessor.setLeaveMutable(true); // like Spring's inbound messages, so the interceptor can set the user
        return MessageBuilder.createMessage(new byte[0], accessor.getMessageHeaders());
    }

    private static Jwt jwtExpiringAt(Instant expiresAt) {
        return Jwt.withTokenValue("token")
                .header("alg", "RS256")
                .subject(USER.toString())
                .issuedAt(expiresAt.minus(Duration.ofMinutes(15)))
                .expiresAt(expiresAt)
                .build();
    }
}
