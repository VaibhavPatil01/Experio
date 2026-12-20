package com.experio.core.auth.oauth;

import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpServer;

import java.io.IOException;
import java.net.InetSocketAddress;
import java.net.URLDecoder;
import java.nio.charset.StandardCharsets;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CopyOnWriteArrayList;

/**
 * Stands in for Google's and GitHub's token and user endpoints (the JDK's built-in HTTP server, no
 * extra dependency). Codes starting with "good" are accepted; the user returned is whatever the test set.
 */
final class FakeOAuthProvider implements AutoCloseable {

    /** Every token request received (form fields), to check PKCE and the redirect URI. */
    final List<Map<String, String>> tokenRequests = new CopyOnWriteArrayList<>();
    volatile String googleUser = "{}";
    volatile String githubUser = "{}";
    volatile String githubEmails = "[]";

    private final HttpServer server;

    FakeOAuthProvider() throws IOException {
        server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        server.createContext("/token", this::token);
        server.createContext("/google/userinfo", exchange -> json(exchange, 200, googleUser));
        server.createContext("/github/user", exchange -> json(exchange, 200, githubUser));
        server.createContext("/github/emails", exchange -> json(exchange, 200, githubEmails));
        server.start();
    }

    String url(String path) {
        return "http://127.0.0.1:" + server.getAddress().getPort() + path;
    }

    private void token(HttpExchange exchange) throws IOException {
        Map<String, String> form = new HashMap<>();
        for (String pair : new String(exchange.getRequestBody().readAllBytes(), StandardCharsets.UTF_8).split("&")) {
            String[] kv = pair.split("=", 2);
            form.put(URLDecoder.decode(kv[0], StandardCharsets.UTF_8), kv.length > 1 ? URLDecoder.decode(kv[1], StandardCharsets.UTF_8) : "");
        }
        tokenRequests.add(form);
        // Like GitHub: a bad code is a 200 with an "error" field
        json(exchange, 200, form.getOrDefault("code", "").startsWith("good")
                ? "{\"access_token\":\"at-" + form.get("code") + "\",\"token_type\":\"bearer\"}"
                : "{\"error\":\"bad_verification_code\"}");
    }

    private static void json(HttpExchange exchange, int status, String body) throws IOException {
        byte[] bytes = body.getBytes(StandardCharsets.UTF_8);
        exchange.getResponseHeaders().add("Content-Type", "application/json");
        exchange.sendResponseHeaders(status, bytes.length);
        exchange.getResponseBody().write(bytes);
        exchange.close();
    }

    @Override
    public void close() {
        server.stop(0);
    }
}
