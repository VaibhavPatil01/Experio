package com.experio.core.common.web;

import com.experio.core.common.error.ErrorCode;
import com.experio.core.common.error.ProblemDetails;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.http.MediaType;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.core.AuthenticationException;
import org.springframework.security.oauth2.server.resource.web.BearerTokenAuthenticationEntryPoint;
import org.springframework.security.oauth2.server.resource.web.access.BearerTokenAccessDeniedHandler;
import org.springframework.security.web.AuthenticationEntryPoint;
import org.springframework.security.web.access.AccessDeniedHandler;
import tools.jackson.databind.json.JsonMapper;

import java.io.IOException;
import java.util.LinkedHashMap;
import java.util.Map;

/**
 * Writes RFC 9457 problem bodies for authentication (401) and authorization (403) failures that
 * Spring Security raises before a request reaches any controller.
 * <p>
 * The standard bearer-token handlers run first so the {@code WWW-Authenticate} header required by
 * RFC 6750 is still set; this class only adds the JSON body, which Spring Security leaves empty.
 */
public class SecurityProblemHandler implements AuthenticationEntryPoint, AccessDeniedHandler {

    private final AuthenticationEntryPoint bearerEntryPoint = new BearerTokenAuthenticationEntryPoint();
    private final AccessDeniedHandler bearerAccessDeniedHandler = new BearerTokenAccessDeniedHandler();
    private final JsonMapper jsonMapper;

    public SecurityProblemHandler(JsonMapper jsonMapper) {
        this.jsonMapper = jsonMapper;
    }

    @Override
    public void commence(HttpServletRequest request, HttpServletResponse response,
                         AuthenticationException authException) throws IOException, ServletException {
        bearerEntryPoint.commence(request, response, authException);
        writeProblem(request, response, ErrorCode.AUTHENTICATION_REQUIRED);
    }

    @Override
    public void handle(HttpServletRequest request, HttpServletResponse response,
                       AccessDeniedException accessDeniedException) throws IOException, ServletException {
        bearerAccessDeniedHandler.handle(request, response, accessDeniedException);
        writeProblem(request, response, ErrorCode.ACCESS_DENIED);
    }

    private void writeProblem(HttpServletRequest request, HttpServletResponse response, ErrorCode errorCode)
            throws IOException {
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("type", "about:blank");
        body.put("title", errorCode.title());
        body.put("status", errorCode.status().value());
        body.put("detail", errorCode.detail());
        body.put("instance", request.getRequestURI());
        body.put(ProblemDetails.CODE_PROPERTY, errorCode.name());

        response.setStatus(errorCode.status().value());
        // JSON is UTF-8 by definition (RFC 8259); Jackson writes UTF-8 bytes to the stream,
        // and the media type matches what Spring MVC uses for its own problem responses.
        response.setContentType(MediaType.APPLICATION_PROBLEM_JSON_VALUE);
        jsonMapper.writeValue(response.getOutputStream(), body);
    }
}
