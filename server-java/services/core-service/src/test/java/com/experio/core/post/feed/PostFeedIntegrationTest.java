package com.experio.core.post.feed;

import com.experio.core.TestcontainersConfiguration;
import com.experio.core.common.pagination.CursorPage;
import com.experio.core.common.pagination.InvalidCursorException;
import com.experio.core.common.security.CurrentUser;
import com.experio.core.company.Company;
import com.experio.core.company.CompanyRepository;
import com.experio.core.post.Post;
import com.experio.core.post.PostDetails;
import com.experio.core.post.PostRepository;
import com.experio.core.post.PostType;
import com.experio.core.user.User;
import com.experio.core.user.UserRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.mail.javamail.JavaMailSender;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;

import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.hamcrest.Matchers.notNullValue;
import static org.hamcrest.Matchers.nullValue;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest
@AutoConfigureMockMvc
@Import(TestcontainersConfiguration.class)
class PostFeedIntegrationTest {

    private static final OffsetDateTime BASE_TIME = OffsetDateTime.of(2026, 12, 1, 10, 0, 0, 0, ZoneOffset.UTC);

    @Autowired
    private PostFeedService feed;

    @Autowired
    private PostRepository postRepository;

    @Autowired
    private UserRepository userRepository;

    @Autowired
    private CompanyRepository companyRepository;

    @Autowired
    private JdbcTemplate jdbc;

    @Autowired
    private MockMvc mockMvc;

    @MockitoBean
    private JavaMailSender mailSender;

    private User author;
    private Company company;

    @BeforeEach
    void setUp() {
        author = userRepository.saveAndFlush(new User("feed-" + UUID.randomUUID() + "@example.com", "Feed Author"));
        company = companyRepository.saveAndFlush(new Company("Feedco " + UUID.randomUUID().toString().substring(0, 8)));
    }

    // ---------------------------------------------------------------- pagination & sorting

    @Test
    void newFeed_walksAllPagesWithoutGapsOrDuplicates() {
        List<Post> posts = seedAtMinutes(0, 1, 2, 3, 4);

        CursorPage<PostSummary> page1 = feed.list(query("new", 2, null), null);
        CursorPage<PostSummary> page2 = feed.list(query("new", 2, page1.nextCursor()), null);
        CursorPage<PostSummary> page3 = feed.list(query("new", 2, page2.nextCursor()), null);

        assertThat(ids(page1)).containsExactly(posts.get(4).getId(), posts.get(3).getId());
        assertThat(ids(page2)).containsExactly(posts.get(2).getId(), posts.get(1).getId());
        assertThat(ids(page3)).containsExactly(posts.get(0).getId());
        assertThat(page3.nextCursor()).isNull();
    }

    @Test
    void newFeed_isStableWhenNewPostsArriveWhileScrolling() {
        List<Post> posts = seedAtMinutes(0, 1, 2, 3);
        CursorPage<PostSummary> page1 = feed.list(query("new", 2, null), null);

        // Someone publishes while the user is reading page 1; with OFFSET paging page 2 would repeat an item
        seedAtMinutes(10);

        CursorPage<PostSummary> page2 = feed.list(query("new", 2, page1.nextCursor()), null);
        assertThat(ids(page2)).containsExactly(posts.get(1).getId(), posts.get(0).getId());
    }

    @Test
    void oldFeed_returnsOldestFirst() {
        List<Post> posts = seedAtMinutes(0, 1, 2);

        assertThat(ids(feed.list(query("old", 10, null), null)))
                .containsExactly(posts.get(0).getId(), posts.get(1).getId(), posts.get(2).getId());
    }

    @Test
    void topFeed_ordersByScoreThenNewest_acrossPages() {
        List<Post> posts = seedAtMinutes(0, 1, 2, 3);
        setVotes(posts.get(0), 5, 0);   // score 5
        setVotes(posts.get(1), 12, 2);  // score 10, older
        setVotes(posts.get(2), 10, 0);  // score 10, newer -> wins the tie
        setVotes(posts.get(3), 0, 1);   // score -1

        CursorPage<PostSummary> page1 = feed.list(query("top", 2, null), null);
        CursorPage<PostSummary> page2 = feed.list(query("top", 2, page1.nextCursor()), null);

        assertThat(ids(page1)).containsExactly(posts.get(2).getId(), posts.get(1).getId());
        assertThat(ids(page2)).containsExactly(posts.get(0).getId(), posts.get(3).getId());
        assertThat(page1.items().getFirst().score()).isEqualTo(10);
    }

    @Test
    void cursor_cannotBeReusedWithAnotherSort_orTamperedWith() {
        seedAtMinutes(0, 1, 2);
        String newCursor = feed.list(query("new", 1, null), null).nextCursor();

        assertThatThrownBy(() -> feed.list(query("top", 1, newCursor), null))
                .isInstanceOf(InvalidCursorException.class);
        assertThatThrownBy(() -> feed.list(query("new", 1, "not-a-cursor"), null))
                .isInstanceOf(InvalidCursorException.class);
    }

    // ---------------------------------------------------------------- filters & search

    @Test
    void filters_combineTechnologyTypeRatingAndCaseInsensitiveRole() {
        Post java = seed("Java backend", "Spring questions", List.of("Java", "Spring Boot"), PostType.INTERVIEW_EXPERIENCE, (short) 5, "SDE 1", false);
        seed("Python role", "Django questions", List.of("Python"), PostType.INTERVIEW_EXPERIENCE, (short) 5, "SDE 1", false);
        seed("Java doubt", "Generics", List.of("Java"), PostType.DOUBT, (short) 5, "SDE 1", false);
        seed("Java low rating", "Streams", List.of("Java"), PostType.INTERVIEW_EXPERIENCE, (short) 2, "SDE 1", false);

        PostFeedQuery query = new PostFeedQuery(null, null, List.of("  " + company.getName().toUpperCase() + " "),
                List.of("sde 1"), List.of(PostType.INTERVIEW_EXPERIENCE), List.of("Java", "Kotlin"), 4, null, 20, null);

        assertThat(ids(feed.list(query, null))).containsExactly(java.getId());
    }

    @Test
    void textSearch_matchesWordStemsInTitleAndContent() {
        Post kafka = seed("Kafka deep dive", "They asked about consumer groups and partitions", List.of(), PostType.DISCUSSION, null, "SDE 2", false);
        seed("Redis caching", "Eviction policies and TTL", List.of(), PostType.DISCUSSION, null, "SDE 2", false);

        PostFeedQuery query = new PostFeedQuery(null, "partition consumer", List.of(company.getName()),
                null, null, null, null, null, 20, null);

        assertThat(ids(feed.list(query, null))).containsExactly(kafka.getId());
    }

    @Test
    void authorFilter_hidesAnonymousPostsUnlessTheViewerIsTheAuthor() {
        Post open = seed("Public story", "text", List.of(), PostType.DISCUSSION, null, "SDE", false);
        Post secret = seed("Anonymous story", "text", List.of(), PostType.DISCUSSION, null, "SDE", true);

        PostFeedQuery byAuthor = new PostFeedQuery(null, null, null, null, null, null, null, author.getId(), 20, null);
        CurrentUser stranger = new CurrentUser(UUID.randomUUID(), false);
        CurrentUser self = new CurrentUser(author.getId(), false);

        assertThat(ids(feed.list(byAuthor, stranger))).containsExactly(open.getId());
        assertThat(ids(feed.list(byAuthor, null))).containsExactly(open.getId());
        assertThat(ids(feed.list(byAuthor, self))).containsExactlyInAnyOrder(open.getId(), secret.getId());
    }

    // ---------------------------------------------------------------- HTTP

    @Test
    void http_returnsPageWithCursor_andMasksAnonymousAuthors() throws Exception {
        seed("Visible", "text", List.of(), PostType.DISCUSSION, null, "SDE", false);
        seed("Hidden author", "text", List.of(), PostType.DISCUSSION, null, "SDE", true);

        mockMvc.perform(get("/api/v1/posts").param("company", company.getName()).param("limit", "1"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.items.length()").value(1))
                .andExpect(jsonPath("$.items[0].title").value("Hidden author"))
                .andExpect(jsonPath("$.items[0].author.id").value(nullValue()))
                .andExpect(jsonPath("$.items[0].author.displayName").value("Anonymous"))
                .andExpect(jsonPath("$.items[0].company.slug").value(company.getSlug()))
                .andExpect(jsonPath("$.nextCursor").value(notNullValue()));
    }

    @Test
    void http_rejectsBadParameters() throws Exception {
        mockMvc.perform(get("/api/v1/posts").param("limit", "500"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("VALIDATION_FAILED"))
                .andExpect(jsonPath("$.errors.limit").exists());

        mockMvc.perform(get("/api/v1/posts").param("sort", "random"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.errors.sort").exists());

        mockMvc.perform(get("/api/v1/posts").param("cursor", "garbage"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("INVALID_CURSOR"));
    }

    // ---------------------------------------------------------------- helpers

    private PostFeedQuery query(String sort, int limit, String cursor) {
        return new PostFeedQuery(sort, null, List.of(company.getName()), null, null, null, null, null, limit, cursor);
    }

    private List<Post> seedAtMinutes(int... minutes) {
        List<Post> posts = new ArrayList<>();
        for (int minute : minutes) {
            Post post = seed("Post at minute " + minute, "text", List.of(), PostType.DISCUSSION, null, "SDE", false);
            jdbc.update("UPDATE posts SET created_at = ? WHERE id = ?", BASE_TIME.plusMinutes(minute), post.getId());
            posts.add(post);
        }
        return posts;
    }

    private Post seed(String title, String text, List<String> technologies, PostType type, Short rating,
                      String role, boolean anonymous) {
        PostDetails details = new PostDetails(role, type, title, "<p>" + text + "</p>", text, null,
                null, null, null, null, rating, null, null,
                technologies, null, null, null, null, null, null, anonymous);
        return postRepository.saveAndFlush(new Post(author, company, details, List.of()));
    }

    private void setVotes(Post post, int up, int down) {
        jdbc.update("UPDATE posts SET upvote_count = ?, downvote_count = ? WHERE id = ?", up, down, post.getId());
    }

    private static List<UUID> ids(CursorPage<PostSummary> page) {
        return page.items().stream().map(PostSummary::id).toList();
    }
}
