package com.experio.gateway.ratelimit;

import org.jspecify.annotations.Nullable;
import org.springframework.http.server.reactive.ServerHttpRequest;

import java.net.InetSocketAddress;
import java.util.List;
import java.util.regex.Pattern;

/**
 * Finds the real client IP, the key of the per-client rate limit.
 * <p>
 * {@code X-Forwarded-For} is a list that every proxy appends to: {@code client, proxy1, proxy2}. But
 * the client can write anything into it, so it is only trusted for hops that a proxy WE trust added:
 * <ol>
 *   <li>If the direct peer (the TCP connection) is not a trusted proxy, it IS the client: the header
 *       is ignored. Otherwise a bot could send a new fake IP with every request and never be limited.</li>
 *   <li>If it is (e.g. the Kubernetes ingress), walk the list from the right and skip trusted proxies;
 *       the first untrusted address is the client.</li>
 * </ol>
 * Same rule as Tomcat's RemoteIpValve, and the same regex the gateway itself uses for its own
 * X-Forwarded headers ({@code spring.cloud.gateway.server.webflux.trusted-proxies}).
 */
final class ClientIpResolver {

    private static final String X_FORWARDED_FOR = "X-Forwarded-For";

    /** null: no proxy is trusted. */
    private final @Nullable Pattern trustedProxies;

    ClientIpResolver(@Nullable String trustedProxiesRegex) {
        this.trustedProxies = trustedProxiesRegex == null || trustedProxiesRegex.isBlank()
                ? null
                : Pattern.compile(trustedProxiesRegex);
    }

    /** @return the client IP, or null when the connection has no remote address */
    @Nullable String resolve(ServerHttpRequest request) {
        InetSocketAddress remote = request.getRemoteAddress();
        // getHostString, not getHostName: never a (slow, spoofable) reverse DNS lookup
        String peer = remote == null ? null : remote.getHostString();
        if (peer == null || !isTrusted(peer)) {
            return peer;
        }

        List<String> hops = request.getHeaders().getValuesAsList(X_FORWARDED_FOR); // splits on commas
        for (int i = hops.size() - 1; i >= 0; i--) {
            String hop = hops.get(i).trim();
            if (!hop.isEmpty() && !isTrusted(hop)) {
                return hop;
            }
        }
        // Every hop is one of our proxies (or there is no header): the leftmost one is the best we know
        return hops.isEmpty() ? peer : hops.getFirst().trim();
    }

    private boolean isTrusted(String address) {
        return trustedProxies != null && trustedProxies.matcher(address).matches();
    }
}
