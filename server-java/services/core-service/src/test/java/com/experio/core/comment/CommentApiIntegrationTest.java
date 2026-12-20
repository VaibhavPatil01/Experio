package com.experio.core.comment;

import com.experio.core.TestcontainersConfiguration;
import com.experio.core.company.Company;
import com.experio.core.company.CompanyRepository;
import com.experio.core.post.Post;
import com.experio.core.post.PostDetails;
import com.experio.core.post.PostRepository;
import com.experio.core.post.PostType;
import com.experio.core.user.User;
import com.experio.core.user.UserRepository;
import com.jayway.jsonpath.JsonPath;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Import;
import org.springframework.dao.DataAccessException;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.mail.javamail.JavaMailSender;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.context.event.ApplicationEvents;
import org.springframework.test.context.event.RecordApplicationEvents;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.test.web.servlet.request.RequestPostProcessor;

import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.stream.Collectors;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.hamcrest.Matchers.nullValue;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.jwt;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest
@AutoConfigureMockMvc
@RecordApplicationEvents
@Import(TestcontainersConfiguration.class)
class CommentApiIntegrationTest {

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private PostRepository postRepository;

    @Autowired
    private UserRepository userRepository;

    @Autowired
    private CompanyRepository companyRepository;

    @Autowired
    private JdbcTemplate jdbc;

    @Autowired
    private ApplicationEvents applicationEvents;

    @MockitoBean
    private JavaMailSender mailSender;

    private User postAuthor;
    private User alice;
    private User bob;
    private User carol;
    private Post post;

    @BeforeEach
    void setUp() {
        postAuthor = newUser("PostAuthor");
        alice = newUser("Alice");
        bob = newUser("Bob");
        carol = newUser("Carol");
        post = newPost(false);
    }

    // ---------------------------------------------------------------- create & threads

    @Test
    void replyToAReply_staysInTheSameThread_andMentionsWhoItAnswers() throws Exception {
        String root = comment(alice, post, "Great write-up", null);
        String firstReply = comment(bob, post, "Agreed", root);

        create(carol, post, "@Bob which round?", firstReply)
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.parentId").value(root))
                .andExpect(jsonPath("$.replyTo.displayName").value("Bob"));

        mockMvc.perform(get(commentsPath(post)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.items.length()").value(1))
                .andExpect(jsonPath("$.items[0].replyCount").value(2))
                .andExpect(jsonPath("$.items[0].replies.length()").value(2))
                .andExpect(jsonPath("$.items[0].replies[1].replyTo.displayName").value("Bob"));

        assertThat(commentCount(post)).isEqualTo(3);
    }

    @Test
    void create_publishesCommentAddedEvent() throws Exception {
        String root = comment(alice, post, "Root", null);
        String reply = comment(bob, post, "Reply", root);

        CommentAddedEvent event = applicationEvents.stream(CommentAddedEvent.class)
                .filter(e -> e.commentId().toString().equals(reply))
                .findFirst().orElseThrow();
        assertThat(event.postAuthorId()).isEqualTo(postAuthor.getId());
        assertThat(event.commentAuthorId()).isEqualTo(bob.getId());
        assertThat(event.parentAuthorId()).isEqualTo(alice.getId());

        // ...and the same event was stored in the outbox, in the comment's transaction
        assertThat(jdbc.queryForObject(
                "SELECT payload ->> 'parentAuthorId' FROM outbox_events WHERE event_type = 'comment.added.v1' AND aggregate_id = ?",
                String.class, UUID.fromString(reply)))
                .isEqualTo(alice.getId().toString());
    }

    @Test
    void create_rejectsBadInput_unknownTargets_andAnonymousCallers() throws Exception {
        create(alice, post, "   ", null)
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.errors.content").exists());

        mockMvc.perform(post("/api/v1/posts/" + UUID.randomUUID() + "/comments").with(as(alice))
                        .contentType(MediaType.APPLICATION_JSON).content("{\"content\":\"hi\"}"))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.code").value("POST_NOT_FOUND"));

        Post otherPost = newPost(false);
        String foreignComment = comment(alice, otherPost, "On another post", null);
        create(bob, post, "Wrong thread", foreignComment)
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("INVALID_PARENT_COMMENT"));

        mockMvc.perform(post(commentsPath(post)).contentType(MediaType.APPLICATION_JSON).content("{\"content\":\"hi\"}"))
                .andExpect(status().isUnauthorized());
    }

    @Test
    void database_rejectsRepliesDeeperThanOneLevel_evenWithoutTheApplication() throws Exception {
        String root = comment(alice, post, "Root", null);
        String reply = comment(bob, post, "Reply", root);

        assertThatThrownBy(() -> jdbc.update(
                "INSERT INTO comments (id, post_id, author_id, parent_id, content) VALUES (?, ?, ?, ?, 'too deep')",
                UUID.randomUUID(), post.getId(), carol.getId(), UUID.fromString(reply)))
                .isInstanceOf(DataAccessException.class)
                .hasMessageContaining("one level deep");
    }

    // ---------------------------------------------------------------- listing

    @Test
    void list_paginatesTopLevel_andPreviewsThreeRepliesPerComment() throws Exception {
        String busy = comment(alice, post, "Busy thread", null);
        for (int i = 1; i <= 5; i++) {
            comment(bob, post, "Reply " + i, busy);
        }
        comment(alice, post, "Second", null);
        comment(alice, post, "Third", null);

        String page1 = mockMvc.perform(get(commentsPath(post)).param("limit", "2"))
                .andExpect(jsonPath("$.items.length()").value(2))
                .andExpect(jsonPath("$.items[0].content").value("Third"))
                .andExpect(jsonPath("$.nextCursor").exists())
                .andReturn().getResponse().getContentAsString();

        mockMvc.perform(get(commentsPath(post)).param("limit", "2").param("cursor", (String) JsonPath.read(page1, "$.nextCursor")))
                .andExpect(jsonPath("$.items.length()").value(1))
                .andExpect(jsonPath("$.items[0].content").value("Busy thread"))
                .andExpect(jsonPath("$.items[0].replyCount").value(5))
                .andExpect(jsonPath("$.items[0].replies.length()").value(3))
                .andExpect(jsonPath("$.items[0].replies[0].content").value("Reply 1"))
                .andExpect(jsonPath("$.nextCursor").value(nullValue()));

        String replies1 = mockMvc.perform(get("/api/v1/comments/" + busy + "/replies").param("limit", "3"))
                .andExpect(jsonPath("$.items.length()").value(3))
                .andReturn().getResponse().getContentAsString();
        mockMvc.perform(get("/api/v1/comments/" + busy + "/replies").param("limit", "3")
                        .param("cursor", (String) JsonPath.read(replies1, "$.nextCursor")))
                .andExpect(jsonPath("$.items[0].content").value("Reply 4"))
                .andExpect(jsonPath("$.items[1].content").value("Reply 5"));
    }

    // ---------------------------------------------------------------- edit & delete

    @Test
    void edit_isOnlyForTheAuthor_andMarksTheCommentEdited() throws Exception {
        String id = comment(alice, post, "Typo", null);

        mockMvc.perform(put("/api/v1/comments/" + id).with(as(bob))
                        .contentType(MediaType.APPLICATION_JSON).content("{\"content\":\"hijack\"}"))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.code").value("COMMENT_FORBIDDEN"));

        mockMvc.perform(put("/api/v1/comments/" + id).with(as(alice))
                        .contentType(MediaType.APPLICATION_JSON).content("{\"content\":\"Fixed\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.content").value("Fixed"))
                .andExpect(jsonPath("$.edited").value(true))
                .andExpect(jsonPath("$.canEdit").value(true));
    }

    @Test
    void softDelete_keepsTheThread_hidesEmptyDeletedComments_andUpdatesCounts() throws Exception {
        String withReplies = comment(alice, post, "Parent", null);
        comment(bob, post, "Child", withReplies);
        String lonely = comment(alice, post, "Lonely", null);
        assertThat(commentCount(post)).isEqualTo(3);

        mockMvc.perform(delete("/api/v1/comments/" + withReplies).with(as(alice))).andExpect(status().isNoContent());
        mockMvc.perform(delete("/api/v1/comments/" + withReplies).with(as(alice))).andExpect(status().isNoContent());
        mockMvc.perform(delete("/api/v1/comments/" + lonely).with(as(alice))).andExpect(status().isNoContent());

        mockMvc.perform(get(commentsPath(post)))
                .andExpect(jsonPath("$.items.length()").value(1))
                .andExpect(jsonPath("$.items[0].deleted").value(true))
                .andExpect(jsonPath("$.items[0].content").value(nullValue()))
                .andExpect(jsonPath("$.items[0].author").value(nullValue()))
                .andExpect(jsonPath("$.items[0].replies[0].content").value("Child"));

        assertThat(commentCount(post)).isEqualTo(1);
    }

    @Test
    void delete_isAllowedForAuthorPostAuthorAndAdmin_only() throws Exception {
        String first = comment(alice, post, "One", null);
        String second = comment(alice, post, "Two", null);

        mockMvc.perform(delete("/api/v1/comments/" + first).with(as(bob)))
                .andExpect(status().isForbidden());
        mockMvc.perform(delete("/api/v1/comments/" + first).with(as(postAuthor)))
                .andExpect(status().isNoContent());
        mockMvc.perform(delete("/api/v1/comments/" + second)
                        .with(jwt().jwt(t -> t.subject(UUID.randomUUID().toString()).claim("roles", List.of("ADMIN")))))
                .andExpect(status().isNoContent());
    }

    // ---------------------------------------------------------------- anonymity & votes

    @Test
    void onAnonymousPosts_thePostAuthorsCommentsStayAnonymous() throws Exception {
        Post anonymousPost = newPost(true);
        String ownComment = comment(postAuthor, anonymousPost, "Author here", null);
        String aliceReply = comment(alice, anonymousPost, "Thanks!", ownComment);

        mockMvc.perform(get(commentsPath(anonymousPost)).with(as(bob)))
                .andExpect(jsonPath("$.items[0].author.id").value(nullValue()))
                .andExpect(jsonPath("$.items[0].author.displayName").value("Anonymous"))
                .andExpect(jsonPath("$.items[0].replies[0].author.displayName").value("Alice"));

        mockMvc.perform(get(commentsPath(anonymousPost)).with(as(postAuthor)))
                .andExpect(jsonPath("$.items[0].author.displayName").value("PostAuthor"));

        // The event tells consumers (notifications) to keep the author hidden too, and only for that comment
        Map<UUID, Boolean> anonymousByComment = applicationEvents.stream(CommentAddedEvent.class)
                .collect(Collectors.toMap(CommentAddedEvent::commentId, CommentAddedEvent::authorAnonymous));
        assertThat(anonymousByComment)
                .containsEntry(UUID.fromString(ownComment), true)
                .containsEntry(UUID.fromString(aliceReply), false);
    }

    @Test
    void commentVotes_updateCounters_andShowTheViewersVote() throws Exception {
        String id = comment(alice, post, "Vote me", null);

        mockMvc.perform(put("/api/v1/comments/" + id + "/vote").with(as(bob))
                        .contentType(MediaType.APPLICATION_JSON).content("{\"value\":1}"))
                .andExpect(jsonPath("$.upvoteCount").value(1))
                .andExpect(jsonPath("$.myVote").value(1));
        mockMvc.perform(put("/api/v1/comments/" + id + "/vote").with(as(carol))
                        .contentType(MediaType.APPLICATION_JSON).content("{\"value\":-1}"))
                .andExpect(jsonPath("$.score").value(0));

        mockMvc.perform(get(commentsPath(post)).with(as(bob)))
                .andExpect(jsonPath("$.items[0].myVote").value(1))
                .andExpect(jsonPath("$.items[0].upvoteCount").value(1))
                .andExpect(jsonPath("$.items[0].downvoteCount").value(1));

        mockMvc.perform(delete("/api/v1/comments/" + id).with(as(alice))).andExpect(status().isNoContent());
        mockMvc.perform(put("/api/v1/comments/" + id + "/vote").with(as(bob))
                        .contentType(MediaType.APPLICATION_JSON).content("{\"value\":1}"))
                .andExpect(status().isNotFound());
    }

    // ---------------------------------------------------------------- helpers

    private String comment(User user, Post target, String content, String parentId) throws Exception {
        String response = create(user, target, content, parentId)
                .andExpect(status().isCreated())
                .andReturn().getResponse().getContentAsString();
        return JsonPath.read(response, "$.id");
    }

    private ResultActions create(User user, Post target, String content, String parentId) throws Exception {
        String body = parentId == null
                ? "{\"content\":\"%s\"}".formatted(content)
                : "{\"content\":\"%s\",\"parentId\":\"%s\"}".formatted(content, parentId);
        return mockMvc.perform(post(commentsPath(target)).with(as(user))
                .contentType(MediaType.APPLICATION_JSON).content(body));
    }

    private static String commentsPath(Post target) {
        return "/api/v1/posts/" + target.getId() + "/comments";
    }

    private int commentCount(Post target) {
        return jdbc.queryForObject("SELECT comment_count FROM posts WHERE id = ?", Integer.class, target.getId());
    }

    private Post newPost(boolean anonymous) {
        Company company = companyRepository.saveAndFlush(new Company("Comments " + UUID.randomUUID().toString().substring(0, 8)));
        PostDetails details = new PostDetails("SDE", PostType.DISCUSSION, "Discuss", "<p>x</p>", "x", null,
                null, null, null, null, null, null, null, null, null, null, null, null, null, null, anonymous);
        return postRepository.saveAndFlush(new Post(postAuthor, company, details, List.of()));
    }

    private User newUser(String name) {
        return userRepository.saveAndFlush(new User(name.toLowerCase() + "-" + UUID.randomUUID() + "@example.com", name));
    }

    private static RequestPostProcessor as(User user) {
        return jwt().jwt(token -> token.subject(user.getId().toString()).claim("roles", List.of("USER")));
    }
}
