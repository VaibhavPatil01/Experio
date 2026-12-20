package com.experio.gateway.ratelimit;

import org.junit.jupiter.api.Test;
import org.springframework.mock.http.server.reactive.MockServerHttpRequest;

import java.net.InetSocketAddress;

import static org.assertj.core.api.Assertions.assertThat;

class ClientIpResolverTest {

    /** Our ingress lives in 10.x.x.x. */
    private final ClientIpResolver resolver = new ClientIpResolver("10\\.\\d+\\.\\d+\\.\\d+");

    @Test
    void aDirectClient_cannotPretendToBeSomeoneElse() {
        // Not a trusted proxy => the header is the client's own invention
        assertThat(resolver.resolve(request("198.51.100.20", "1.2.3.4"))).isEqualTo("198.51.100.20");
    }

    @Test
    void behindTheIngress_theClientIsTheAddressTheIngressSaw() {
        assertThat(resolver.resolve(request("10.0.0.5", "203.0.113.7"))).isEqualTo("203.0.113.7");
    }

    @Test
    void behindTheIngress_aFakeEntryAddedByTheClient_isIgnored() {
        // The client sent "X-Forwarded-For: 1.2.3.4"; the ingress appended the real address
        assertThat(resolver.resolve(request("10.0.0.5", "1.2.3.4, 203.0.113.7"))).isEqualTo("203.0.113.7");
        // ...also through two of our proxies
        assertThat(resolver.resolve(request("10.0.0.5", "1.2.3.4, 203.0.113.7, 10.0.0.9"))).isEqualTo("203.0.113.7");
    }

    @Test
    void edgeCases() {
        assertThat(resolver.resolve(request("10.0.0.5", null))).as("no header").isEqualTo("10.0.0.5");
        assertThat(resolver.resolve(request("10.0.0.5", "10.0.0.8"))).as("only our proxies").isEqualTo("10.0.0.8");
        assertThat(resolver.resolve(MockServerHttpRequest.get("/").build())).as("no remote address").isNull();
    }

    @Test
    void withoutTrustedProxies_theHeaderIsNeverBelieved() {
        assertThat(new ClientIpResolver("").resolve(request("10.0.0.5", "203.0.113.7"))).isEqualTo("10.0.0.5");
        assertThat(new ClientIpResolver(null).resolve(request("10.0.0.5", "203.0.113.7"))).isEqualTo("10.0.0.5");
    }

    private static MockServerHttpRequest request(String peer, String xForwardedFor) {
        MockServerHttpRequest.BaseBuilder<?> builder = MockServerHttpRequest.get("/api/v1/auth/login")
                .remoteAddress(new InetSocketAddress(peer, 51000));
        if (xForwardedFor != null) {
            builder.header("X-Forwarded-For", xForwardedFor);
        }
        return builder.build();
    }
}
