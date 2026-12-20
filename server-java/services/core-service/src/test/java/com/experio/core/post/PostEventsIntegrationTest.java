package com.experio.core.post;

import com.experio.core.TestcontainersConfiguration;
import com.experio.core.user.User;
import com.experio.core.user.UserRepository;
import com.jayway.jsonpath.JsonPath;
import org.junit.jupiter.api.BeforeEach;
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
import org.springframework.test.context.event.ApplicationEvents;
import org.springframework.test.context.event.RecordApplicationEvents;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.RequestPostProcessor;

import java.util.List;
import java.util.Map;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.jwt;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** Post changes must reach other services: every write puts exactly one event into the outbox. */
@SpringBootTest
@AutoConfigureMockMvc
@RecordApplicationEvents
@Import(TestcontainersConfiguration.class)
class PostEventsIntegrationTest {

    private static final String POSTS = "/api/v1/posts";

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private UserRepository userRepository;

    @Autowired
    private JdbcTemplate jdbc;

    @Autowired
    private ApplicationEvents applicationEvents;

    @MockitoBean
    private JavaMailSender mailSender;

    private User author;
    private String companyName;

    @BeforeEach
    void setUp() {
        author = userRepository.saveAndFlush(new User("author-" + UUID.randomUUID() + "@example.com", "Author"));
        companyName = "Hooli " + UUID.randomUUID().toString().substring(0, 8);
    }

    @Test
    void create_publishesASnapshot_withPlainTextAndRounds_butNoPrivateDetails() throws Exception {
        UUID id = create("Hooli backend interview");

        assertThat(applicationEvents.stream(PostPublishedEvent.class)).singleElement().satisfies(event -> {
            PostSnapshot post = event.post();
            assertThat(post.postId()).isEqualTo(id);
            assertThat(post.authorId()).isEqualTo(author.getId());
            assertThat(post.anonymous()).isTrue();
            assertThat(post.company()).isEqualTo(companyName);
            assertThat(post.contentText()).contains("Two DSA rounds").doesNotContain("<p>");
            assertThat(post.technologies()).containsExactly("Java", "Spring Boot");
            assertThat(post.rounds()).extracting(PostSnapshot.Round::roundType)
                    .containsExactly(RoundType.ONLINE_ASSESSMENT, RoundType.TECHNICAL_INTERVIEW);
            assertThat(post.rounds().get(1).questionsAsked()).containsExactly("LRU cache");
            assertThat(post.createdAt()).isNotNull();
            assertThat(post.version()).isZero();
        });

        // What actually leaves the service: the JSON in the outbox. Salary and rating must not be in it.
        Map<String, Object> row = outboxRow(id, "post.published.v1");
        assertThat(row).containsEntry("aggregate_type", "post");
        String payload = (String) row.get("payload");
        assertThat((String) JsonPath.read(payload, "$.post.company")).isEqualTo(companyName);
        assertThat(payload).doesNotContain("salary", "totalCtc", "rating", "<script");
        // The wire format consumers rely on (ai-service's PostEvents fixture mirrors it):
        // ids and timestamps as ISO-8601 strings, enums by name, the version as a number
        assertThat((String) JsonPath.read(payload, "$.post.postId")).isEqualTo(id.toString());
        assertThat((String) JsonPath.read(payload, "$.post.createdAt")).matches("\\d{4}-\\d{2}-\\d{2}T[\\d:.]+Z");
        assertThat((String) JsonPath.read(payload, "$.post.rounds[1].roundType")).isEqualTo("TECHNICAL_INTERVIEW");
        assertThat((Integer) JsonPath.read(payload, "$.post.version")).isZero();
    }

    @Test
    void update_publishesTheNewState_withTheBumpedVersion() throws Exception {
        UUID id = create("Old title");

        mockMvc.perform(put(POSTS + "/" + id).with(as(author)).header(HttpHeaders.IF_MATCH, "\"0\"")
                        .contentType(MediaType.APPLICATION_JSON).content(body("New title")))
                .andExpect(status().isOk());

        assertThat(applicationEvents.stream(PostUpdatedEvent.class)).singleElement().satisfies(event -> {
            assertThat(event.post().postId()).isEqualTo(id);
            assertThat(event.post().title()).isEqualTo("New title");
            assertThat(event.post().version()).isEqualTo(1);
        });
        assertThat(outboxRow(id, "post.updated.v1")).isNotEmpty();
    }

    @Test
    void readsAndRejectedWrites_publishNothing() throws Exception {
        UUID id = create("Quiet post");
        applicationEvents.clear();

        mockMvc.perform(get(POSTS + "/" + id)).andExpect(status().isOk());
        mockMvc.perform(put(POSTS + "/" + id).with(as(author)).header(HttpHeaders.IF_MATCH, "\"7\"")
                        .contentType(MediaType.APPLICATION_JSON).content(body("Stale edit")))
                .andExpect(status().isPreconditionFailed());

        assertThat(applicationEvents.stream(PostUpdatedEvent.class)).isEmpty();
        assertThat(jdbc.queryForObject("SELECT count(*) FROM outbox_events WHERE aggregate_id = ?",
                Integer.class, id)).isEqualTo(1); // only the "published" event of the create
    }

    @Test
    void delete_publishesTheId() throws Exception {
        UUID id = create("Short-lived post");

        mockMvc.perform(delete(POSTS + "/" + id).with(as(author))).andExpect(status().isNoContent());

        assertThat(applicationEvents.stream(PostDeletedEvent.class)).containsExactly(new PostDeletedEvent(id));
        assertThat(outboxRow(id, "post.deleted.v1")).isNotEmpty();
    }

    // ---------------------------------------------------------------- helpers

    private UUID create(String title) throws Exception {
        String response = mockMvc.perform(post(POSTS).with(as(author))
                        .contentType(MediaType.APPLICATION_JSON).content(body(title)))
                .andExpect(status().isCreated())
                .andReturn().getResponse().getContentAsString();
        return UUID.fromString(JsonPath.read(response, "$.id"));
    }

    private Map<String, Object> outboxRow(UUID aggregateId, String eventType) {
        return jdbc.queryForMap(
                "SELECT aggregate_type, payload::text AS payload FROM outbox_events WHERE aggregate_id = ? AND event_type = ?",
                aggregateId, eventType);
    }

    private static RequestPostProcessor as(User user) {
        return jwt().jwt(token -> token.subject(user.getId().toString()).claim("roles", List.of("USER")));
    }

    private String body(String title) {
        return """
                {
                  "company": "%s",
                  "role": "SDE 1",
                  "postType": "INTERVIEW_EXPERIENCE",
                  "title": "%s",
                  "content": "<p>Two DSA rounds</p><script>alert('xss')</script>",
                  "interviewResult": "SELECTED",
                  "rating": 4,
                  "salary": { "base": 2000000, "totalCtc": 2400000.50, "currency": "INR" },
                  "technologies": ["Java", "Spring Boot"],
                  "anonymous": true,
                  "rounds": [
                    { "roundType": "ONLINE_ASSESSMENT", "experienceAndTips": "Practice arrays" },
                    { "roundType": "TECHNICAL_INTERVIEW", "questionsAsked": ["LRU cache"], "experienceAndTips": "Think aloud" }
                  ]
                }
                """.formatted(companyName, title);
    }
}
