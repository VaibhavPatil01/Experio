package com.experio.gateway;

import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;

/**
 * The single public entry point. Browsers talk only to the gateway; the services sit behind it.
 * <p>
 * What lives here (cross-cutting, the same for every service): routing, CORS, rate limiting,
 * forwarded headers, timeouts. What does NOT: authentication. Every service still verifies the JWT
 * itself (zero trust), so a request that bypasses the gateway, or a bug in a route, never reaches
 * data unauthenticated.
 */
@SpringBootApplication
public class ApiGatewayApplication {

    public static void main(String[] args) {
        SpringApplication.run(ApiGatewayApplication.class, args);
    }
}
