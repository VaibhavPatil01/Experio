package com.experio.notification.realtime;

import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Lazy;
import org.springframework.messaging.simp.config.ChannelRegistration;
import org.springframework.messaging.simp.config.MessageBrokerRegistry;
import org.springframework.scheduling.TaskScheduler;
import org.springframework.web.socket.config.annotation.EnableWebSocketMessageBroker;
import org.springframework.web.socket.config.annotation.StompEndpointRegistry;
import org.springframework.web.socket.config.annotation.WebSocketMessageBrokerConfigurer;
import org.springframework.web.socket.config.annotation.WebSocketTransportRegistration;

/**
 * STOMP over a plain WebSocket at {@code /ws/notifications}; the browser uses {@code @stomp/stompjs}.
 * No SockJS fallback: every browser we support speaks WebSocket natively.
 * <p>
 * The broker is Spring's in-memory "simple broker". It only knows the sessions connected to THIS
 * instance, which is fine while notification-service runs as one instance. With several instances,
 * a push from instance A would miss a user connected to instance B; the fix then is a shared broker
 * (RabbitMQ via {@code enableStompBrokerRelay}) or Redis pub/sub between instances.
 */
@Configuration(proxyBeanMethods = false)
@EnableWebSocketMessageBroker
class WebSocketConfig implements WebSocketMessageBrokerConfigurer {

    static final String ENDPOINT = "/ws/notifications";

    private final StompAuthChannelInterceptor authInterceptor;
    private final WebSocketProperties properties;
    private final TaskScheduler heartbeatScheduler;

    // @Lazy: the scheduler bean is created by @EnableWebSocketMessageBroker itself, i.e. by the
    // configuration this class is part of; a lazy proxy breaks that cycle
    WebSocketConfig(StompAuthChannelInterceptor authInterceptor, WebSocketProperties properties,
                    @Lazy @Qualifier("messageBrokerTaskScheduler") TaskScheduler heartbeatScheduler) {
        this.authInterceptor = authInterceptor;
        this.properties = properties;
        this.heartbeatScheduler = heartbeatScheduler;
    }

    @Override
    public void registerStompEndpoints(StompEndpointRegistry registry) {
        registry.addEndpoint(ENDPOINT)
                // Cross-site WebSocket hijacking protection: the handshake is anonymous, so a page on
                // another site must not be able to open it in the user's browser
                .setAllowedOriginPatterns(properties.allowedOrigins().toArray(String[]::new));
        registry.setErrorHandler(new StompErrorHandler());
    }

    @Override
    public void configureMessageBroker(MessageBrokerRegistry registry) {
        registry.enableSimpleBroker("/queue")
                // Heartbeats every 10 s both ways: dead connections (closed laptop lid, lost Wi-Fi) are
                // detected and cleaned up, and proxies do not close an idle socket
                .setHeartbeatValue(new long[] {10_000, 10_000})
                .setTaskScheduler(heartbeatScheduler);
        registry.setUserDestinationPrefix(UserQueues.USER_PREFIX);
        // No setApplicationDestinationPrefixes: there are no @MessageMapping handlers, clients only listen
    }

    @Override
    public void configureClientInboundChannel(ChannelRegistration registration) {
        registration.interceptors(authInterceptor);
    }

    @Override
    public void configureWebSocketTransport(WebSocketTransportRegistration registration) {
        registration
                // Clients only send tiny CONNECT/SUBSCRIBE frames (the JWT is the biggest part)
                .setMessageSizeLimit(16 * 1024)
                // A socket must send CONNECT quickly, so anonymous sockets cannot sit idle
                .setTimeToFirstMessage(10_000)
                // A client that stops reading is disconnected instead of buffering forever
                .setSendTimeLimit(15_000)
                .setSendBufferSizeLimit(512 * 1024);
    }
}
