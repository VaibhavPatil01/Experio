package com.experio.core.auth.oauth;

import com.experio.core.TestcontainersConfiguration;
import com.experio.core.auth.RefreshTokenService;
import com.experio.core.auth.RegistrationService;
import com.experio.core.user.User;
import jakarta.servlet.http.Cookie;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Import;
import org.springframework.http.HttpHeaders;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.mail.javamail.JavaMailSender;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.web.util.UriComponentsBuilder;

import java.io.IOException;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** Sign in with Google/GitHub end to end, against a fake provider and a real database. */
@SpringBootTest
@AutoConfigureMockMvc
@Import(TestcontainersConfiguration.class)
class OAuthLoginIntegrationTest {

    private static final String API = "https://api.experio.test";
    private static final String SUCCESS = "https://app.experio.test/oauth/callback";
    private static final String FAILURE = "https://app.experio.test/login";

    private static final FakeOAuthProvider provider = startProvider();

    @DynamicPropertySource
    static void providers(DynamicPropertyRegistry registry) {
        registry.add("experio.auth.oauth.redirect-base-url", () -> API);
        registry.add("experio.auth.oauth.success-url", () -> SUCCESS);
        registry.add("experio.auth.oauth.failure-url", () -> FAILURE);
        for (String id : List.of("google", "github")) {
            String prefix = "experio.auth.oauth.providers." + id + ".";
            registry.add(prefix + "client-id", () -> id + "-client");
            registry.add(prefix + "client-secret", () -> id + "-secret");
            registry.add(prefix + "token-uri", () -> provider.url("/token"));
        }
        registry.add("experio.auth.oauth.providers.google.user-info-uri", () -> provider.url("/google/userinfo"));
        registry.add("experio.auth.oauth.providers.github.user-info-uri", () -> provider.url("/github/user"));
        registry.add("experio.auth.oauth.providers.github.emails-uri", () -> provider.url("/github/emails"));
    }

    @AfterAll
    static void stopProvider() {
        provider.close();
    }

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private RegistrationService registrationService;

    @Autowired
    private RefreshTokenService refreshTokenService;

    @Autowired
    private JdbcTemplate jdbc;

    @MockitoBean
    private JavaMailSender mailSender;

    @Test
    void start_redirectsToTheProvider_withStateAndPkce_andAFlowCookie() throws Exception {
        Flow flow = start("google");

        Map<String, List<String>> query = UriComponentsBuilder.fromUriString(flow.location).build().getQueryParams();
        assertThat(flow.location).startsWith("https://accounts.google.com/o/oauth2/v2/auth?");
        assertThat(query.get("client_id")).containsExactly("google-client");
        assertThat(query.get("redirect_uri")).containsExactly(API + "/api/v1/auth/oauth/google/callback");
        assertThat(query.get("code_challenge_method")).containsExactly("S256");
        assertThat(flow.setCookie).contains("HttpOnly").contains("SameSite=Lax").contains("Max-Age=600");
        assertThat(flow.cookie).startsWith("google." + flow.state + ".");
    }

    @Test
    void aNewGoogleUser_isCreated_verified_withoutPassword_andLoggedIn_thenRecognisedNextTime() throws Exception {
        String email = "new-" + UUID.randomUUID() + "@gmail.com";
        String subject = "g-" + UUID.randomUUID();
        provider.googleUser = googleUser(subject, email, true);

        Flow flow = start("google");
        MockHttpServletResponse response = callback("google", "good-1", flow.state, flow.cookie);

        assertThat(response.getRedirectedUrl()).isEqualTo(SUCCESS);
        assertThat(response.getHeaders(HttpHeaders.SET_COOKIE))
                .anySatisfy(cookie -> assertThat(cookie).startsWith("experio_refresh=").contains("HttpOnly"))
                .anySatisfy(cookie -> assertThat(cookie).startsWith("experio_oauth=;").contains("Max-Age=0"));
        // PKCE: the verifier sent with the code hashes to the challenge sent with the login redirect
        Map<String, String> tokenRequest = provider.tokenRequests.getLast();
        assertThat(OAuthController.challenge(tokenRequest.get("code_verifier"))).isEqualTo(flow.challenge);
        assertThat(tokenRequest.get("redirect_uri")).isEqualTo(API + "/api/v1/auth/oauth/google/callback");

        Map<String, Object> user = jdbc.queryForMap(
                "SELECT id, password_hash, email_verified_at, display_name FROM users WHERE email = ?", email);
        assertThat(user.get("password_hash")).isNull();
        assertThat(user.get("email_verified_at")).isNotNull();
        assertThat(user.get("display_name")).isEqualTo("Asha Rao");
        assertThat(jdbc.queryForObject("SELECT count(*) FROM user_profiles WHERE user_id = ?", Long.class, user.get("id"))).isOne();

        // Same Google account again, even after changing its email at Google: same Experio user
        provider.googleUser = googleUser(subject, "changed-" + email, true);
        Flow again = start("google");
        assertThat(callback("google", "good-2", again.state, again.cookie).getRedirectedUrl()).isEqualTo(SUCCESS);
        assertThat(jdbc.queryForObject("SELECT count(*) FROM user_identities WHERE subject = ?", Long.class, subject)).isOne();
        assertThat(jdbc.queryForObject("SELECT count(*) FROM users WHERE email LIKE ?", Long.class, "%" + email)).isOne();
    }

    @Test
    void anUnverifiedPasswordAccount_isClaimedByTheVerifiedOwner_andTheSquatterLosesAccess() throws Exception {
        String email = "victim-" + UUID.randomUUID() + "@gmail.com";
        // Someone registered the victim's address with their own password and never verified it
        User squatted = registrationService.register(email, "Squatter", "squatter-password");
        refreshTokenService.startSession(squatted);
        provider.googleUser = googleUser("g-" + UUID.randomUUID(), email, true);

        Flow flow = start("google");
        assertThat(callback("google", "good-3", flow.state, flow.cookie).getRedirectedUrl()).isEqualTo(SUCCESS);

        Map<String, Object> user = jdbc.queryForMap("SELECT id, password_hash, email_verified_at FROM users WHERE email = ?", email);
        assertThat(user.get("id")).isEqualTo(squatted.getId());
        assertThat(user.get("password_hash")).isNull();
        assertThat(user.get("email_verified_at")).isNotNull();
        // Only the session just started by the owner is still alive
        assertThat(jdbc.queryForObject("SELECT count(*) FROM refresh_tokens WHERE user_id = ? AND revoked_at IS NULL",
                Long.class, squatted.getId())).isOne();
    }

    @Test
    void forgedOrCancelledCallbacks_neverRedeemACode() throws Exception {
        Flow flow = start("google");
        int tokenCalls = provider.tokenRequests.size();

        assertThat(callback("google", "good-4", "someone-elses-state", flow.cookie).getRedirectedUrl())
                .isEqualTo(FAILURE + "?oauthError=invalid_state");
        assertThat(callback("google", "good-4", flow.state, null).getRedirectedUrl())
                .isEqualTo(FAILURE + "?oauthError=invalid_state");
        // A flow cookie of one provider is no good for another
        assertThat(callback("github", "good-4", flow.state, flow.cookie).getRedirectedUrl())
                .isEqualTo(FAILURE + "?oauthError=invalid_state");
        assertThat(mockMvc.perform(get("/api/v1/auth/oauth/google/callback").param("error", "access_denied")
                .param("state", flow.state).cookie(new Cookie(OAuthController.STATE_COOKIE, flow.cookie)))
                .andReturn().getResponse().getRedirectedUrl()).isEqualTo(FAILURE + "?oauthError=cancelled");

        assertThat(provider.tokenRequests).hasSize(tokenCalls);
        // A code the provider rejects
        assertThat(callback("google", "expired-code", flow.state, flow.cookie).getRedirectedUrl())
                .isEqualTo(FAILURE + "?oauthError=provider_error");
    }

    @Test
    void github_usesTheVerifiedPrimaryEmail_andRefusesAccountsWithoutOne() throws Exception {
        long githubId = Math.abs(UUID.randomUUID().getMostSignificantBits() % 1_000_000_000L);
        String email = "dev-" + UUID.randomUUID() + "@users.example.com";
        provider.githubUser = "{\"id\":" + githubId + ",\"login\":\"octo-dev\",\"name\":null}";
        provider.githubEmails = """
                [{"email":"old-%1$s","primary":false,"verified":true},
                 {"email":"%1$s","primary":true,"verified":true}]
                """.formatted(email);

        Flow flow = start("github");
        assertThat(callback("github", "good-5", flow.state, flow.cookie).getRedirectedUrl()).isEqualTo(SUCCESS);
        assertThat(jdbc.queryForObject("SELECT display_name FROM users WHERE email = ?", String.class, email)).isEqualTo("octo-dev");

        // No verified email at all: linking by email would be unsafe, and there is nothing to create
        provider.githubUser = "{\"id\":" + (githubId + 1) + ",\"login\":\"no-mail\"}";
        provider.githubEmails = "[{\"email\":\"unverified-%s\",\"primary\":true,\"verified\":false}]".formatted(email);
        Flow refused = start("github");
        assertThat(callback("github", "good-6", refused.state, refused.cookie).getRedirectedUrl())
                .isEqualTo(FAILURE + "?oauthError=email_not_verified");
        assertThat(jdbc.queryForObject("SELECT count(*) FROM users WHERE email = ?", Long.class, "unverified-" + email)).isZero();
    }

    @Test
    void anUnknownOrSwitchedOffProvider_isNotFound() throws Exception {
        mockMvc.perform(get("/api/v1/auth/oauth/facebook"))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.code").value("OAUTH_PROVIDER_NOT_FOUND"));
    }

    // ---------------------------------------------------------------- helpers

    private record Flow(String location, String state, String challenge, String cookie, String setCookie) {
    }

    private Flow start(String providerId) throws Exception {
        MockHttpServletResponse response = mockMvc.perform(get("/api/v1/auth/oauth/" + providerId))
                .andExpect(status().isFound())
                .andReturn().getResponse();
        String location = response.getRedirectedUrl();
        Map<String, List<String>> query = UriComponentsBuilder.fromUriString(location).build().getQueryParams();
        Cookie cookie = response.getCookie(OAuthController.STATE_COOKIE);
        return new Flow(location, query.get("state").getFirst(), query.get("code_challenge").getFirst(),
                cookie.getValue(), response.getHeader(HttpHeaders.SET_COOKIE));
    }

    private MockHttpServletResponse callback(String providerId, String code, String state, String flowCookie) throws Exception {
        var request = get("/api/v1/auth/oauth/" + providerId + "/callback").param("code", code).param("state", state);
        if (flowCookie != null) {
            request.cookie(new Cookie(OAuthController.STATE_COOKIE, flowCookie));
        }
        MockHttpServletResponse response = mockMvc.perform(request).andExpect(status().isFound()).andReturn().getResponse();
        return response;
    }

    private static String googleUser(String subject, String email, boolean verified) {
        return """
                {"sub":"%s","email":"%s","email_verified":%s,"name":"Asha Rao"}
                """.formatted(subject, email, verified);
    }

    private static FakeOAuthProvider startProvider() {
        try {
            return new FakeOAuthProvider();
        } catch (IOException e) {
            throw new IllegalStateException(e);
        }
    }
}
