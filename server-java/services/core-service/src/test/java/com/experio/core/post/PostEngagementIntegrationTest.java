package com.experio.core.post;

import com.experio.core.TestcontainersConfiguration;
import com.experio.core.common.security.CurrentUser;
import com.experio.core.company.Company;
import com.experio.core.company.CompanyRepository;
import com.experio.core.user.User;
import com.experio.core.user.UserRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Import;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.mail.javamail.JavaMailSender;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.RequestPostProcessor;

import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.Callable;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.nullValue;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.jwt;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest
@AutoConfigureMockMvc
@Import(TestcontainersConfiguration.class)
class PostEngagementIntegrationTest {

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private PostEngagementService engagementService;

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

    private User author;
    private User voter;
    private Post post;

    @BeforeEach
    void setUp() {
        author = newUser("Author");
        voter = newUser("Voter");
        Company company = companyRepository.saveAndFlush(new Company("Votes " + UUID.randomUUID().toString().substring(0, 8)));
        PostDetails details = new PostDetails("SDE", PostType.DISCUSSION, "Vote on me", "<p>x</p>", "x", null,
                null, null, null, null, null, null, null, null, null, null, null, null, null, null, false);
        post = postRepository.saveAndFlush(new Post(author, company, details, List.of()));
    }

    // ---------------------------------------------------------------- votes over HTTP

    @Test
    void vote_isIdempotent_canSwitch_andCanBeRemoved() throws Exception {
        vote(voter, 1).andExpect(status().isOk())
                .andExpect(jsonPath("$.upvoteCount").value(1))
                .andExpect(jsonPath("$.downvoteCount").value(0))
                .andExpect(jsonPath("$.score").value(1))
                .andExpect(jsonPath("$.myVote").value(1));

        // Same request again (retry / double click): nothing changes
        vote(voter, 1).andExpect(jsonPath("$.upvoteCount").value(1)).andExpect(jsonPath("$.score").value(1));

        // Switch to downvote: one request moves the vote from one counter to the other
        vote(voter, -1).andExpect(jsonPath("$.upvoteCount").value(0))
                .andExpect(jsonPath("$.downvoteCount").value(1))
                .andExpect(jsonPath("$.score").value(-1))
                .andExpect(jsonPath("$.myVote").value(-1));

        mockMvc.perform(delete(votePath()).with(as(voter)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.downvoteCount").value(0))
                .andExpect(jsonPath("$.myVote").value(nullValue()));

        // Removing again is still fine
        mockMvc.perform(delete(votePath()).with(as(voter))).andExpect(status().isOk());
    }

    @Test
    void vote_rejectsInvalidValues_unknownPosts_andAnonymousCallers() throws Exception {
        vote(voter, 0).andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.errors.valueValid").exists());

        mockMvc.perform(put("/api/v1/posts/" + UUID.randomUUID() + "/vote").with(as(voter))
                        .contentType(MediaType.APPLICATION_JSON).content("{\"value\":1}"))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.code").value("POST_NOT_FOUND"));

        mockMvc.perform(put(votePath()).contentType(MediaType.APPLICATION_JSON).content("{\"value\":1}"))
                .andExpect(status().isUnauthorized());
    }

    // ---------------------------------------------------------------- counter correctness

    @Test
    void concurrentVotesFromManyUsers_areAllCounted() throws Exception {
        List<User> voters = new ArrayList<>();
        for (int i = 0; i < 20; i++) {
            voters.add(newUser("Crowd" + i));
        }

        runConcurrently(voters.stream()
                .map(user -> (Callable<Object>) () -> engagementService.vote(post.getId(), actor(user), 1))
                .toList());

        assertThat(counts()).containsExactly(20, 0);
    }

    @Test
    void concurrentDoubleClicksFromOneUser_countOnce() throws Exception {
        List<Callable<Object>> clicks = new ArrayList<>();
        for (int i = 0; i < 10; i++) {
            clicks.add(() -> engagementService.vote(post.getId(), actor(voter), 1));
        }

        runConcurrently(clicks);

        assertThat(counts()).containsExactly(1, 0);
        assertThat(jdbc.queryForObject("SELECT count(*) FROM post_votes WHERE post_id = ?", Long.class, post.getId()))
                .isEqualTo(1);
    }

    @Test
    void deletingAVoter_removesTheirVoteFromTheCounters() {
        engagementService.vote(post.getId(), actor(voter), 1);
        User second = newUser("Second");
        engagementService.vote(post.getId(), actor(second), -1);
        assertThat(counts()).containsExactly(1, 1);

        // ON DELETE CASCADE removes the vote rows; the trigger keeps the counters in sync
        userRepository.deleteById(voter.getId());

        assertThat(counts()).containsExactly(0, 1);
    }

    // ---------------------------------------------------------------- bookmarks & viewer state

    @Test
    void bookmarks_areIdempotent_andListedUnderMe() throws Exception {
        mockMvc.perform(put(bookmarkPath()).with(as(voter))).andExpect(status().isNoContent());
        mockMvc.perform(put(bookmarkPath()).with(as(voter))).andExpect(status().isNoContent());

        mockMvc.perform(get("/api/v1/users/me/bookmarks").with(as(voter)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.items.length()").value(1))
                .andExpect(jsonPath("$.items[0].id").value(post.getId().toString()))
                .andExpect(jsonPath("$.items[0].bookmarked").value(true));

        mockMvc.perform(delete(bookmarkPath()).with(as(voter))).andExpect(status().isNoContent());
        mockMvc.perform(delete(bookmarkPath()).with(as(voter))).andExpect(status().isNoContent());

        mockMvc.perform(get("/api/v1/users/me/bookmarks").with(as(voter)))
                .andExpect(jsonPath("$.items.length()").value(0));

        mockMvc.perform(get("/api/v1/users/me/bookmarks")).andExpect(status().isUnauthorized());
    }

    @Test
    void feedAndDetail_showTheViewersOwnVoteAndBookmark_only() throws Exception {
        engagementService.vote(post.getId(), actor(voter), -1);
        engagementService.bookmark(post.getId(), actor(voter));
        String company = post.getCompany().getName();

        mockMvc.perform(get("/api/v1/posts").param("company", company).with(as(voter)))
                .andExpect(jsonPath("$.items[0].myVote").value(-1))
                .andExpect(jsonPath("$.items[0].bookmarked").value(true));

        mockMvc.perform(get("/api/v1/posts").param("company", company))
                .andExpect(jsonPath("$.items[0].myVote").value(nullValue()))
                .andExpect(jsonPath("$.items[0].bookmarked").value(false));

        mockMvc.perform(get("/api/v1/posts/" + post.getId()).with(as(voter)))
                .andExpect(jsonPath("$.myVote").value(-1))
                .andExpect(jsonPath("$.bookmarked").value(true))
                .andExpect(jsonPath("$.downvoteCount").value(1));

        mockMvc.perform(get("/api/v1/posts/" + post.getId()).with(as(author)))
                .andExpect(jsonPath("$.myVote").value(nullValue()))
                .andExpect(jsonPath("$.bookmarked").value(false));
    }

    @Test
    void votingDoesNotChangeThePostVersion_soAuthorEditsDoNotConflict() {
        long before = jdbc.queryForObject("SELECT version FROM posts WHERE id = ?", Long.class, post.getId());

        engagementService.vote(post.getId(), actor(voter), 1);

        assertThat(jdbc.queryForObject("SELECT version FROM posts WHERE id = ?", Long.class, post.getId()))
                .isEqualTo(before);
    }

    // ---------------------------------------------------------------- helpers

    private org.springframework.test.web.servlet.ResultActions vote(User user, int value) throws Exception {
        return mockMvc.perform(put(votePath()).with(as(user))
                .contentType(MediaType.APPLICATION_JSON).content("{\"value\":" + value + "}"));
    }

    private String votePath() {
        return "/api/v1/posts/" + post.getId() + "/vote";
    }

    private String bookmarkPath() {
        return "/api/v1/posts/" + post.getId() + "/bookmark";
    }

    private List<Integer> counts() {
        return jdbc.queryForObject("SELECT upvote_count, downvote_count FROM posts WHERE id = ?",
                (rs, rowNum) -> List.of(rs.getInt(1), rs.getInt(2)), post.getId());
    }

    private void runConcurrently(List<Callable<Object>> tasks) throws Exception {
        CountDownLatch start = new CountDownLatch(1);
        try (ExecutorService executor = Executors.newFixedThreadPool(tasks.size())) {
            List<Future<Object>> futures = tasks.stream()
                    .map(task -> executor.submit(() -> {
                        start.await();
                        return task.call();
                    }))
                    .toList();
            start.countDown();
            for (Future<Object> future : futures) {
                future.get();
            }
        }
    }

    private User newUser(String name) {
        return userRepository.saveAndFlush(new User(name.toLowerCase() + "-" + UUID.randomUUID() + "@example.com", name));
    }

    private static CurrentUser actor(User user) {
        return new CurrentUser(user.getId(), false);
    }

    private static RequestPostProcessor as(User user) {
        return jwt().jwt(token -> token.subject(user.getId().toString()).claim("roles", List.of("USER")));
    }
}
