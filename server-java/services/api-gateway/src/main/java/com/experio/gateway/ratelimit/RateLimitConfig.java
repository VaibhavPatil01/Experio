package com.experio.gateway.ratelimit;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.cloud.gateway.filter.ratelimit.KeyResolver;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import reactor.core.publisher.Mono;

/**
 * Rate limiting: a token bucket per (route, client IP), stored in Redis by the gateway's
 * {@code RedisRateLimiter}, so every gateway instance shares the same buckets. The limits themselves
 * are per route, in application.yaml.
 * <p>
 * Why per IP and not per user: the gateway does not verify JWTs (the services do), and an unverified
 * {@code sub} is attacker-controlled; a bot would just invent a new user id per request. The cost:
 * people behind one NAT (a college network) share a bucket, so the general limit is generous and only
 * the auth endpoints are strict.
 * <p>
 * If Redis is down, the limiter lets requests through (fails open) and logs an error: availability
 * of the whole site matters more than rate limiting for a few minutes.
 */
@Configuration(proxyBeanMethods = false)
class RateLimitConfig {

    /** Referenced by the routes as {@code #{@clientIpKeyResolver}}. */
    @Bean
    KeyResolver clientIpKeyResolver(@Value("${spring.cloud.gateway.server.webflux.trusted-proxies:}") String trustedProxies) {
        ClientIpResolver resolver = new ClientIpResolver(trustedProxies);
        // Empty when no address is known: the filter then rejects the request (deny-empty-key)
        return exchange -> Mono.justOrEmpty(resolver.resolve(exchange.getRequest()));
    }
}
