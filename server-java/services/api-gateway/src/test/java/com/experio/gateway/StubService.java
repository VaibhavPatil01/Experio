package com.experio.gateway;

import reactor.core.publisher.Mono;
import reactor.netty.DisposableServer;
import reactor.netty.http.server.HttpServer;
import reactor.netty.http.server.HttpServerRequest;
import tools.jackson.databind.json.JsonMapper;

import java.util.LinkedHashMap;
import java.util.Map;
import java.util.concurrent.atomic.AtomicInteger;

/**
 * Stands in for a real service behind the gateway: answers every HTTP request with what it received
 * (which service, path, forwarded headers) and echoes WebSocket messages.
 */
public final class StubService implements AutoCloseable {

    private static final JsonMapper JSON = JsonMapper.builder().build();

    private final String name;
    private final AtomicInteger requests = new AtomicInteger();
    private final DisposableServer server;

    public StubService(String name) {
        this.name = name;
        this.server = HttpServer.create()
                .host("127.0.0.1")
                .port(0)
                .route(routes -> routes
                        .ws("/ws/notifications", (in, out) -> {
                            String origin = in.headers().get("Origin");
                            return out.sendString(in.receive().asString()
                                    .map(text -> name + " echo: " + text + " origin=" + origin));
                        })
                        .route(request -> true, (request, response) -> {
                            requests.incrementAndGet();
                            String body = JSON.writeValueAsString(describe(request));
                            return request.receive().then()
                                    .then(response.header("Content-Type", "application/json")
                                            .sendString(Mono.just(body)).then());
                        }))
                .bindNow();
    }

    public String url() {
        return "http://127.0.0.1:" + server.port();
    }

    /** HTTP requests that reached this service (a rejected request never gets here). */
    public int requests() {
        return requests.get();
    }

    private Map<String, Object> describe(HttpServerRequest request) {
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("service", name);
        body.put("method", request.method().name());
        body.put("path", request.uri());
        body.put("xForwardedFor", request.requestHeaders().get("X-Forwarded-For"));
        body.put("xForwardedHost", request.requestHeaders().get("X-Forwarded-Host"));
        body.put("xForwardedProto", request.requestHeaders().get("X-Forwarded-Proto"));
        return body;
    }

    @Override
    public void close() {
        server.disposeNow();
    }
}
