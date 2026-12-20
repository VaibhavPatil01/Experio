package com.experio.core.post;

import com.experio.core.TestcontainersConfiguration;
import com.experio.core.auth.AccessTokenService;
import com.experio.core.user.User;
import com.experio.core.user.UserRepository;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.context.annotation.Import;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.mail.javamail.JavaMailSender;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.web.client.RestClient;

import java.net.URI;
import java.util.UUID;
import java.util.function.Consumer;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Runs on a real Tomcat (MockMvc has no Tomcat, so no RemoteIpValve): the way core-service sees a
 * request that came through the API gateway.
 */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
@Import(TestcontainersConfiguration.class)
class ForwardedHeadersIntegrationTest {

    @LocalServerPort
    private int port;

    @Autowired
    private UserRepository userRepository;

    @Autowired
    private AccessTokenService accessTokens;

    @MockitoBean
    private JavaMailSender mailSender;

    @Test
    void behindTheGateway_theLocationHeaderPointsAtThePublicAddress() {
        URI location = createPost(headers -> {
            // What the gateway adds (the test client connects from 127.0.0.1, a trusted internal address)
            headers.set("X-Forwarded-Host", "api.experio.example");
            headers.set("X-Forwarded-Proto", "https");
            headers.set("X-Forwarded-Port", "443");
            headers.set("X-Forwarded-For", "203.0.113.7");
        });

        assertThat(location.toString()).startsWith("https://api.experio.example/api/v1/posts/");
    }

    @Test
    void calledDirectly_theLocationHeaderPointsAtThisService() {
        URI location = createPost(headers -> { });

        assertThat(location.toString()).startsWith("http://localhost:" + port + "/api/v1/posts/");
    }

    private URI createPost(Consumer<HttpHeaders> extraHeaders) {
        User author = userRepository.saveAndFlush(new User("fwd-" + UUID.randomUUID() + "@example.com", "Forwarded"));
        String body = """
                {"company":"Globex %s","role":"SDE","postType":"DISCUSSION","title":"Behind a proxy",
                 "content":"<p>Hello</p>"}
                """.formatted(UUID.randomUUID().toString().substring(0, 8));

        ResponseEntity<Void> response = RestClient.create("http://localhost:" + port)
                .post().uri("/api/v1/posts")
                .headers(headers -> {
                    headers.setBearerAuth(accessTokens.issue(author).value());
                    extraHeaders.accept(headers);
                })
                .contentType(MediaType.APPLICATION_JSON)
                .body(body)
                .retrieve()
                .toBodilessEntity();

        assertThat(response.getStatusCode().value()).isEqualTo(201);
        return response.getHeaders().getLocation();
    }
}
