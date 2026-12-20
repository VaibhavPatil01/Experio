package com.experio.core.common.web;

import org.junit.jupiter.api.Test;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.authentication.InsufficientAuthenticationException;
import tools.jackson.core.type.TypeReference;
import tools.jackson.databind.json.JsonMapper;

import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;

class SecurityProblemHandlerTest {

    private final JsonMapper jsonMapper = JsonMapper.builder().build();
    private final SecurityProblemHandler handler = new SecurityProblemHandler(jsonMapper);

    @Test
    void commence_writes401ProblemBody_andKeepsBearerChallengeHeader() throws Exception {
        MockHttpServletRequest request = new MockHttpServletRequest("GET", "/api/v1/users/me");
        MockHttpServletResponse response = new MockHttpServletResponse();

        handler.commence(request, response, new InsufficientAuthenticationException("no token"));

        assertThat(response.getStatus()).isEqualTo(401);
        assertThat(response.getHeader(HttpHeaders.WWW_AUTHENTICATE)).startsWith("Bearer");
        assertThat(response.getContentType()).startsWith(MediaType.APPLICATION_PROBLEM_JSON_VALUE);
        assertThat(body(response))
                .containsEntry("status", 401)
                .containsEntry("title", "Authentication required")
                .containsEntry("code", "AUTHENTICATION_REQUIRED")
                .containsEntry("instance", "/api/v1/users/me");
    }

    @Test
    void handle_writes403ProblemBody() throws Exception {
        MockHttpServletRequest request = new MockHttpServletRequest("DELETE", "/api/v1/admin/users/42");
        MockHttpServletResponse response = new MockHttpServletResponse();

        handler.handle(request, response, new AccessDeniedException("not an admin"));

        assertThat(response.getStatus()).isEqualTo(403);
        assertThat(response.getContentType()).startsWith(MediaType.APPLICATION_PROBLEM_JSON_VALUE);
        assertThat(body(response))
                .containsEntry("status", 403)
                .containsEntry("title", "Access denied")
                .containsEntry("code", "ACCESS_DENIED");
    }

    private Map<String, Object> body(MockHttpServletResponse response) throws Exception {
        return jsonMapper.readValue(response.getContentAsString(), new TypeReference<>() {
        });
    }
}
