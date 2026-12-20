package com.experio.core.user;

import com.experio.core.TestcontainersConfiguration;
import com.experio.core.auth.AuthSession;
import com.experio.core.auth.InvalidCredentialsException;
import com.experio.core.auth.InvalidRefreshTokenException;
import com.experio.core.auth.LoginService;
import com.experio.core.auth.RegistrationService;
import com.experio.core.auth.SessionService;
import com.experio.core.comment.CommentRequest;
import com.experio.core.comment.CommentService;
import com.experio.core.common.security.CurrentUser;
import com.experio.core.company.Company;
import com.experio.core.company.CompanyRepository;
import com.experio.core.post.Post;
import com.experio.core.post.PostDetails;
import com.experio.core.post.PostEngagementService;
import com.experio.core.post.PostRepository;
import com.experio.core.post.PostType;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Import;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.mail.javamail.JavaMailSender;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.test.web.servlet.request.RequestPostProcessor;

import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.hamcrest.Matchers.allOf;
import static org.hamcrest.Matchers.containsString;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.jwt;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest
@AutoConfigureMockMvc
@Import(TestcontainersConfiguration.class)
class AccountDeletionIntegrationTest {

    private static final String PASSWORD = "correct horse battery";

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private RegistrationService registrationService;

    @Autowired
    private LoginService loginService;

    @Autowired
    private SessionService sessionService;

    @Autowired
    private PostEngagementService engagementService;

    @Autowired
    private CommentService commentService;

    @Autowired
    private PostRepository postRepository;

    @Autowired
    private UserRepository userRepository;

    @Autowired
    private CompanyRepository companyRepository;

    @Autowired
    private JdbcTemplate jdbc;

    @MockitoBean
    private JavaMailSender mailSender;

    @Test
    void deletingTheAccount_erasesPersonalData_keepsContributionsAnonymous_andAnnouncesIt() throws Exception {
        String email = "leaving-" + UUID.randomUUID() + "@example.com";
        User leaving = verifiedUser(email);
        AuthSession session = loginService.login(email, PASSWORD);

        // Someone else's post that the leaving user voted on and bookmarked
        Post othersPost = newPost(userRepository.saveAndFlush(new User("other-" + UUID.randomUUID() + "@example.com", "Other")));
        engagementService.vote(othersPost.getId(), actor(leaving), 1);
        engagementService.bookmark(othersPost.getId(), actor(leaving));
        // The leaving user's own post and comment
        Post ownPost = newPost(leaving);
        UUID commentId = commentService.create(othersPost.getId(), actor(leaving), new CommentRequest("Thanks, very useful", null)).id();
        assertThat(upvotes(othersPost)).isEqualTo(1);

        deleteMe(leaving, "{\"password\":\"" + PASSWORD + "\"}")
                .andExpect(status().isNoContent())
                // The browser drops the refresh cookie at once
                .andExpect(header().string(HttpHeaders.SET_COOKIE,
                        allOf(containsString("experio_refresh="), containsString("Max-Age=0"))));

        // Personal data is gone (ON DELETE CASCADE), and the vote triggers fixed the counters
        UUID id = leaving.getId();
        assertThat(count("SELECT count(*) FROM users WHERE id = ?", id)).isZero();
        assertThat(count("SELECT count(*) FROM user_profiles WHERE user_id = ?", id)).isZero();
        assertThat(count("SELECT count(*) FROM refresh_tokens WHERE user_id = ?", id)).isZero();
        assertThat(count("SELECT count(*) FROM post_votes WHERE user_id = ?", id)).isZero();
        assertThat(count("SELECT count(*) FROM post_bookmarks WHERE user_id = ?", id)).isZero();
        assertThat(upvotes(othersPost)).isZero();

        // Contributions stay for other readers, but nothing points to the person any more (ON DELETE SET NULL)
        assertThat(jdbc.queryForObject("SELECT author_id FROM posts WHERE id = ?", UUID.class, ownPost.getId())).isNull();
        assertThat(jdbc.queryForObject("SELECT author_id FROM comments WHERE id = ?", UUID.class, commentId)).isNull();

        // The other services are told, through the outbox, in the same transaction as the delete
        assertThat(jdbc.queryForList("""
                        SELECT payload ->> 'userId' FROM outbox_events
                        WHERE event_type = 'user.deleted.v1' AND aggregate_type = 'user' AND aggregate_id = ?
                        """, String.class, id))
                .containsExactly(id.toString());

        // The old session and the old password are dead; the access token no longer finds anyone
        assertThatThrownBy(() -> sessionService.refresh(session.refreshToken().rawValue()))
                .isInstanceOf(InvalidRefreshTokenException.class);
        assertThatThrownBy(() -> loginService.login(email, PASSWORD))
                .isInstanceOf(InvalidCredentialsException.class);
        mockMvc.perform(get("/api/v1/users/me").with(as(leaving)))
                .andExpect(status().isNotFound());

        // The email is free again: the person can come back with a fresh account
        User returning = registrationService.register(email, "Returning", PASSWORD);
        assertThat(returning.getId()).isNotEqualTo(id);
    }

    @Test
    void aWrongPassword_isRefused_andNothingIsDeletedOrAnnounced() throws Exception {
        User user = verifiedUser("careful-" + UUID.randomUUID() + "@example.com");

        deleteMe(user, "{\"password\":\"not my password\"}")
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.code").value("PASSWORD_CONFIRMATION_FAILED"));

        assertThat(count("SELECT count(*) FROM users WHERE id = ?", user.getId())).isOne();
        assertThat(count("SELECT count(*) FROM outbox_events WHERE event_type = 'user.deleted.v1' AND aggregate_id = ?",
                user.getId())).isZero();
    }

    @Test
    void anAccountWithoutAPassword_cannotBeConfirmed_soItIsNotDeleted() throws Exception {
        User noPassword = userRepository.saveAndFlush(new User("nopw-" + UUID.randomUUID() + "@example.com", "No Password"));

        deleteMe(noPassword, "{\"password\":\"anything\"}")
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.code").value("PASSWORD_CONFIRMATION_FAILED"));

        assertThat(count("SELECT count(*) FROM users WHERE id = ?", noPassword.getId())).isOne();
    }

    @Test
    void theRequestNeedsAPassword_andALoggedInUser() throws Exception {
        User user = verifiedUser("strict-" + UUID.randomUUID() + "@example.com");

        deleteMe(user, "{}").andExpect(status().isBadRequest());
        deleteMe(user, "{\"password\":\"   \"}").andExpect(status().isBadRequest());

        mockMvc.perform(delete("/api/v1/users/me")
                        .contentType(MediaType.APPLICATION_JSON).content("{\"password\":\"" + PASSWORD + "\"}"))
                .andExpect(status().isUnauthorized());

        assertThat(count("SELECT count(*) FROM users WHERE id = ?", user.getId())).isOne();
    }

    @Test
    void deletingTwice_findsNoAccountTheSecondTime() throws Exception {
        User user = verifiedUser("twice-" + UUID.randomUUID() + "@example.com");
        String body = "{\"password\":\"" + PASSWORD + "\"}";

        deleteMe(user, body).andExpect(status().isNoContent());
        deleteMe(user, body).andExpect(status().isNotFound());

        assertThat(count("SELECT count(*) FROM outbox_events WHERE event_type = 'user.deleted.v1' AND aggregate_id = ?",
                user.getId())).isOne();
    }

    // ---------------------------------------------------------------- helpers

    private ResultActions deleteMe(User user, String body) throws Exception {
        return mockMvc.perform(delete("/api/v1/users/me").with(as(user))
                .contentType(MediaType.APPLICATION_JSON).content(body));
    }

    private User verifiedUser(String email) {
        User user = registrationService.register(email, "Leaving User", PASSWORD);
        jdbc.update("UPDATE users SET email_verified_at = now() WHERE id = ?", user.getId());
        return user;
    }

    private Post newPost(User author) {
        Company company = companyRepository.saveAndFlush(new Company("Erase " + UUID.randomUUID().toString().substring(0, 8)));
        PostDetails details = new PostDetails("SDE", PostType.DISCUSSION, "My interview", "<p>x</p>", "x", null,
                null, null, null, null, null, null, null, null, null, null, null, null, null, null, false);
        return postRepository.saveAndFlush(new Post(author, company, details, List.of()));
    }

    private int upvotes(Post post) {
        return jdbc.queryForObject("SELECT upvote_count FROM posts WHERE id = ?", Integer.class, post.getId());
    }

    private long count(String sql, UUID id) {
        return jdbc.queryForObject(sql, Long.class, id);
    }

    private static CurrentUser actor(User user) {
        return new CurrentUser(user.getId(), false);
    }

    private static RequestPostProcessor as(User user) {
        return jwt().jwt(token -> token.subject(user.getId().toString()).claim("roles", List.of("USER")));
    }
}
