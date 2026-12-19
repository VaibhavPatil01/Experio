package com.experio.notification.realtime;

import java.util.Set;

/**
 * The only destinations a client may subscribe to.
 * <p>
 * A client subscribes to {@code /user/queue/notifications}; Spring rewrites that to a queue private to
 * the WebSocket session (e.g. {@code /queue/notifications-user5f2a...}). The server sends with
 * {@code convertAndSendToUser(userId, "/queue/notifications", ...)}, and Spring delivers to every
 * session of that user: every open tab and device.
 */
public final class UserQueues {

    /** Server side: the destination given to {@code convertAndSendToUser}. */
    public static final String NOTIFICATIONS = "/queue/notifications";
    public static final String UNREAD_COUNT = "/queue/unread-count";

    static final String USER_PREFIX = "/user";

    /** Client side: what a browser subscribes to. Everything else is rejected. */
    static final Set<String> SUBSCRIBABLE = Set.of(USER_PREFIX + NOTIFICATIONS, USER_PREFIX + UNREAD_COUNT);

    private UserQueues() {
    }
}
