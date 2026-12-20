package com.experio.notification.realtime;

import org.springframework.boot.context.properties.ConfigurationProperties;

import java.util.List;

/**
 * @param allowedOrigins browser origins allowed to open the WebSocket (the frontend). Patterns are
 *                       allowed, e.g. {@code https://*.vercel.app} for preview deployments.
 */
@ConfigurationProperties(prefix = "experio.websocket")
public record WebSocketProperties(List<String> allowedOrigins) {

    public WebSocketProperties {
        allowedOrigins = allowedOrigins == null ? List.of() : List.copyOf(allowedOrigins);
    }
}
