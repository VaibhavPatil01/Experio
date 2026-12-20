package com.experio.gateway;

import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.context.annotation.Import;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpMethod;
import org.springframework.http.MediaType;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.web.reactive.server.WebTestClient;
import org.springframework.web.reactive.socket.WebSocketMessage;
import org.springframework.web.reactive.socket.client.ReactorNettyWebSocketClient;
import reactor.core.publisher.Mono;

import java.net.URI;
import java.time.Duration;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * The real gateway (Netty, routes, CORS, Redis rate limiter) in front of two stub services.
 * <p>
 * The test client connects from 127.0.0.1, which the default config trusts as a proxy, so a test can
 * play "the ingress forwarded a request from client X" with an X-Forwarded-For header. Each test uses
 * its own client IP, so the rate-limit buckets of different tests never interfere.
 */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
@Import(TestcontainersConfiguration.class)
class GatewayIntegrationTest {

    private static final String FRONTEND = "http://localhost:5173";
    private static final StubService CORE = new StubService("core");
    private static final StubService NOTIFICATION = new StubService("notification");
    private static final StubService AI = new StubService("ai");
    private static final AtomicInteger NEXT_IP = new AtomicInteger(1);

    @DynamicPropertySource
    static void serviceUrls(DynamicPropertyRegistry registry) {
        registry.add("experio.services.core-url", CORE::url);
        registry.add("experio.services.notification-url", NOTIFICATION::url);
        registry.add("experio.services.ai-url", AI::url);
    }

    @AfterAll
    static void stopStubs() {
        CORE.close();
        NOTIFICATION.close();
        AI.close();
    }

    @LocalServerPort
    private int port;

    private WebTestClient client;

    @BeforeEach
    void setUp() {
        client = WebTestClient.bindToServer()
                .baseUrl("http://127.0.0.1:" + port)
                .responseTimeout(Duration.ofSeconds(10))
                .build();
    }

    @Test
    void eachPath_reachesItsService() {
        expectService(HttpMethod.GET, "/api/v1/posts?limit=5", "core");
        expectService(HttpMethod.GET, "/api/v1/auth/jwks", "core");
        expectService(HttpMethod.POST, "/api/v1/auth/login", "core");
        expectService(HttpMethod.GET, "/api/v1/notifications", "notification");
        expectService(HttpMethod.GET, "/api/v1/notifications/unread-count", "notification");
        expectService(HttpMethod.PUT, "/api/v1/notifications/read-all", "notification");
        expectService(HttpMethod.GET, "/api/v1/ai/search?q=kafka", "ai");
        expectService(HttpMethod.GET, "/api/v1/ai/recommendations", "ai");
    }

    @Test
    void aiEndpoints_allowABurstOf30PerClient_thenAnswer429() {
        search(nextIp()).expectStatus().isOk(); // warm-up, as in the auth test

        String visitor = nextIp();
        for (int i = 1; i <= 30; i++) {
            search(visitor).expectStatus().isOk();
        }
        // One token trickles back per second, so a slow machine may get one or two more through
        int status = 0;
        int aiBefore = 0;
        for (int extra = 0; extra < 5 && status != 429; extra++) {
            aiBefore = AI.requests();
            status = search(visitor).returnResult(String.class).getStatus().value();
        }
        assertThat(status).isEqualTo(429);
        assertThat(AI.requests()).as("a rejected search never costs a Gemini call").isEqualTo(aiBefore);

        // Other parts of the API are limited separately: the same visitor can still read posts
        client.get().uri("/api/v1/posts").header("X-Forwarded-For", visitor).exchange().expectStatus().isOk();
    }

    @Test
    void pathsOutsideThePublicApi_areNeverProxied() {
        int coreBefore = CORE.requests();
        int notificationBefore = NOTIFICATION.requests();

        // The services' own actuator endpoints (and anything else) are not reachable from outside
        client.get().uri("/actuator/env").exchange().expectStatus().isNotFound();
        client.get().uri("/internal/anything").exchange().expectStatus().isNotFound();
        client.get().uri("/ws/something-else").exchange().expectStatus().isNotFound();

        assertThat(CORE.requests()).isEqualTo(coreBefore);
        assertThat(NOTIFICATION.requests()).isEqualTo(notificationBefore);
        // The gateway's own health stays available for the platform
        client.get().uri("/actuator/health").exchange().expectStatus().isOk();
    }

    @Test
    void services_learnThePublicAddress_butNeverAClientSuppliedForwardedFor() {
        client.get().uri("/api/v1/posts")
                .header("X-Forwarded-For", "203.0.113.7")
                .exchange()
                .expectStatus().isOk()
                .expectBody()
                // The gateway keeps only X-Forwarded-For entries that match trusted-proxies: an address
                // that merely appears in a header is never passed on as a fact
                .jsonPath("$.xForwardedFor").value(String.class, value -> assertThat(value)
                        .doesNotContain("203.0.113.7").contains("127.0.0.1"))
                // Host and proto: what the client really connected to (used for Location headers)
                .jsonPath("$.xForwardedHost").isEqualTo("127.0.0.1:" + port)
                .jsonPath("$.xForwardedProto").isEqualTo("http");
    }

    @Test
    void authEndpoints_allowABurstOf20PerClient_thenAnswer429() {
        // Warm up on another client: the first request pays for connection setup and Lua script loading
        login(nextIp()).expectStatus().isOk();

        String attacker = nextIp();
        for (int i = 1; i <= 20; i++) {
            login(attacker).expectStatus().isOk();
        }
        int coreBefore = CORE.requests();

        // Remaining counts TOKENS, and a login costs 3: one token has trickled back in, still too few
        login(attacker)
                .expectStatus().isEqualTo(429)
                .expectHeader().value("X-RateLimit-Remaining", remaining -> assertThat(Integer.parseInt(remaining)).isLessThan(3));
        assertThat(CORE.requests()).as("a rejected request never reaches the service").isEqualTo(coreBefore);

        // The bucket is per client: everyone else can still log in
        login(nextIp()).expectStatus().isOk();
    }

    @Test
    void accountDeletion_allows5AttemptsPerClient_butReadingTheAccountIsNotLimitedByIt() {
        deleteAccount(nextIp()).expectStatus().isOk(); // warm-up, as in the auth test

        String attacker = nextIp();
        for (int i = 1; i <= 5; i++) {
            deleteAccount(attacker).expectStatus().isOk();
        }
        int coreBefore = CORE.requests();
        deleteAccount(attacker).expectStatus().isEqualTo(429);
        assertThat(CORE.requests()).as("a rejected attempt never reaches the service").isEqualTo(coreBefore);

        // GET /users/me is on the normal route: the same client can still load its account
        for (int i = 1; i <= 10; i++) {
            client.get().uri("/api/v1/users/me").header("X-Forwarded-For", attacker).exchange().expectStatus().isOk();
        }
    }

    @Test
    void cors_preflightIsAnsweredByTheGateway_forTheFrontendOnly() {
        int coreBefore = CORE.requests();

        client.options().uri("/api/v1/posts/42")
                .header(HttpHeaders.ORIGIN, FRONTEND)
                .header(HttpHeaders.ACCESS_CONTROL_REQUEST_METHOD, "PUT")
                .header(HttpHeaders.ACCESS_CONTROL_REQUEST_HEADERS, "authorization,if-match")
                .exchange()
                .expectStatus().isOk()
                .expectHeader().valueEquals(HttpHeaders.ACCESS_CONTROL_ALLOW_ORIGIN, FRONTEND)
                .expectHeader().valueEquals(HttpHeaders.ACCESS_CONTROL_ALLOW_CREDENTIALS, "true")
                .expectHeader().value(HttpHeaders.ACCESS_CONTROL_ALLOW_METHODS, methods -> assertThat(methods).contains("PUT"));
        assertThat(CORE.requests()).as("preflights stop at the gateway").isEqualTo(coreBefore);

        client.options().uri("/api/v1/posts/42")
                .header(HttpHeaders.ORIGIN, "https://evil.example")
                .header(HttpHeaders.ACCESS_CONTROL_REQUEST_METHOD, "PUT")
                .exchange()
                .expectStatus().isForbidden();
    }

    @Test
    void cors_letsTheFrontendReadTheEtagAndLocationHeaders() {
        client.get().uri("/api/v1/posts/42")
                .header(HttpHeaders.ORIGIN, FRONTEND)
                .header("X-Forwarded-For", nextIp())
                .exchange()
                .expectStatus().isOk()
                .expectHeader().valueEquals(HttpHeaders.ACCESS_CONTROL_ALLOW_ORIGIN, FRONTEND)
                .expectHeader().value(HttpHeaders.ACCESS_CONTROL_EXPOSE_HEADERS,
                        exposed -> assertThat(exposed).contains("ETag", "Location"));
    }

    @Test
    void webSockets_areProxiedToTheNotificationService_withTheBrowsersOrigin() {
        AtomicReference<String> reply = new AtomicReference<>();

        openWebSocket(FRONTEND, session -> session.send(Mono.just(session.textMessage("ping")))
                .thenMany(session.receive().take(1).map(WebSocketMessage::getPayloadAsText).doOnNext(reply::set))
                .then());

        // notification-service checks the Origin itself, so the gateway must pass it through
        assertThat(reply.get()).isEqualTo("notification echo: ping origin=" + FRONTEND);
    }

    @Test
    void webSockets_fromAnotherWebsite_areRejectedAtTheGateway() {
        assertThatThrownBy(() -> openWebSocket("https://evil.example", session -> session.close()))
                .hasMessageContaining("403");
    }

    // ---------------------------------------------------------------- helpers

    private void expectService(HttpMethod method, String path, String service) {
        client.method(method).uri(path)
                .header("X-Forwarded-For", nextIp())
                .exchange()
                .expectStatus().isOk()
                .expectBody()
                .jsonPath("$.service").isEqualTo(service)
                .jsonPath("$.path").isEqualTo(path);
    }

    private WebTestClient.ResponseSpec login(String clientIp) {
        return client.post().uri("/api/v1/auth/login")
                .header("X-Forwarded-For", clientIp)
                .header(HttpHeaders.CONTENT_TYPE, "application/json")
                .bodyValue("{\"email\":\"a@example.com\",\"password\":\"x\"}")
                .exchange();
    }

    private WebTestClient.ResponseSpec deleteAccount(String clientIp) {
        return client.method(HttpMethod.DELETE).uri("/api/v1/users/me")
                .header("X-Forwarded-For", clientIp)
                .contentType(MediaType.APPLICATION_JSON)
                .bodyValue("{\"password\":\"guess\"}")
                .exchange();
    }

    private WebTestClient.ResponseSpec search(String clientIp) {
        return client.get().uri("/api/v1/ai/search?q=kafka").header("X-Forwarded-For", clientIp).exchange();
    }

    private void openWebSocket(String origin, org.springframework.web.reactive.socket.WebSocketHandler handler) {
        HttpHeaders headers = new HttpHeaders();
        headers.setOrigin(origin);
        headers.add("X-Forwarded-For", nextIp());
        new ReactorNettyWebSocketClient()
                .execute(URI.create("ws://127.0.0.1:" + port + "/ws/notifications"), headers, handler)
                .block(Duration.ofSeconds(10));
    }

    /** TEST-NET-3 addresses (RFC 5737), a new one per call. */
    private static String nextIp() {
        return "203.0.113." + NEXT_IP.getAndIncrement();
    }
}
