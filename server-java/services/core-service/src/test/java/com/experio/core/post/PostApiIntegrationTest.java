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
import org.springframework.mail.javamail.JavaMailSender;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.RequestPostProcessor;

import java.util.List;
import java.util.UUID;

import static org.hamcrest.Matchers.endsWith;
import static org.hamcrest.Matchers.not;
import static org.hamcrest.Matchers.containsString;
import static org.hamcrest.Matchers.nullValue;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.jwt;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest
@AutoConfigureMockMvc
@Import(TestcontainersConfiguration.class)
class PostApiIntegrationTest {

    private static final String POSTS = "/api/v1/posts";

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private UserRepository userRepository;

    @MockitoBean
    private JavaMailSender mailSender;

    private User author;
    private User otherUser;
    private String companyName;

    @BeforeEach
    void setUp() {
        author = newUser("Author");
        otherUser = newUser("Other");
        companyName = "Initech " + UUID.randomUUID().toString().substring(0, 8);
    }

    // ---------------------------------------------------------------- create

    @Test
    void create_returns201_withLocationEtag_andSanitizedContent() throws Exception {
        mockMvc.perform(post(POSTS).with(as(author)).contentType(MediaType.APPLICATION_JSON)
                        .content(body("Initech SDE interview", false, "  " + companyName + "  ")))
                .andExpect(status().isCreated())
                .andExpect(header().string(HttpHeaders.LOCATION, containsString(POSTS + "/")))
                .andExpect(header().string(HttpHeaders.ETAG, "\"0\""))
                .andExpect(jsonPath("$.company.name").value(companyName))
                .andExpect(jsonPath("$.content").value(not(containsString("script"))))
                .andExpect(jsonPath("$.content").value(containsString("<p>Two DSA rounds</p>")))
                .andExpect(jsonPath("$.author.id").value(author.getId().toString()))
                .andExpect(jsonPath("$.editable").value(true))
                .andExpect(jsonPath("$.score").value(0))
                .andExpect(jsonPath("$.rounds[1].position").value(1))
                .andExpect(jsonPath("$.rounds[1].roundType").value("TECHNICAL_INTERVIEW"))
                .andExpect(jsonPath("$.salary.totalCtc").value(2400000.5));
    }

    @Test
    void create_withoutToken_returns401() throws Exception {
        mockMvc.perform(post(POSTS).contentType(MediaType.APPLICATION_JSON).content(body("x", false, companyName)))
                .andExpect(status().isUnauthorized());
    }

    @Test
    void create_withInvalidBody_returns400_withFieldErrors() throws Exception {
        String invalid = """
                {"company":"%s","role":"SDE","postType":"INTERVIEW_EXPERIENCE","title":"",
                 "rating":9,
                 "salary":{"totalCtc":1000000},
                 "rounds":[{"roundType":"HR_INTERVIEW","experienceAndTips":""}]}
                """.formatted(companyName);

        mockMvc.perform(post(POSTS).with(as(author)).contentType(MediaType.APPLICATION_JSON).content(invalid))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("VALIDATION_FAILED"))
                .andExpect(jsonPath("$.errors.title").exists())
                .andExpect(jsonPath("$.errors.rating").exists())
                .andExpect(jsonPath("$.errors['salary.currencyGivenForAmounts']").exists())
                .andExpect(jsonPath("$.errors['rounds[0].experienceAndTips']").exists());
    }

    // ---------------------------------------------------------------- read

    @Test
    void get_isPublic_countsViews_andHidesAnonymousAuthorFromOthers() throws Exception {
        String id = createPost(author, true);

        mockMvc.perform(get(POSTS + "/" + id))
                .andExpect(status().isOk())
                .andExpect(header().string(HttpHeaders.ETAG, "\"0\""))
                .andExpect(jsonPath("$.author.id").value(nullValue()))
                .andExpect(jsonPath("$.author.displayName").value("Anonymous"))
                .andExpect(jsonPath("$.editable").value(false))
                .andExpect(jsonPath("$.viewCount").value(1));

        mockMvc.perform(get(POSTS + "/" + id).with(as(otherUser)))
                .andExpect(jsonPath("$.author.displayName").value("Anonymous"))
                .andExpect(jsonPath("$.viewCount").value(2));

        mockMvc.perform(get(POSTS + "/" + id).with(as(author)))
                .andExpect(jsonPath("$.author.id").value(author.getId().toString()))
                .andExpect(jsonPath("$.author.displayName").value("Author"))
                .andExpect(jsonPath("$.editable").value(true));
    }

    @Test
    void get_unknownPost_returns404() throws Exception {
        mockMvc.perform(get(POSTS + "/" + UUID.randomUUID()))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.code").value("POST_NOT_FOUND"));
    }

    @Test
    void get_showsDeletedUser_whenAuthorAccountIsGone() throws Exception {
        String id = createPost(author, false);
        userRepository.deleteById(author.getId());

        mockMvc.perform(get(POSTS + "/" + id))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.author.id").value(nullValue()))
                .andExpect(jsonPath("$.author.displayName").value("Deleted user"));
    }

    // ---------------------------------------------------------------- update

    @Test
    void update_byAuthorWithCurrentEtag_succeeds_andReturnsNextEtag() throws Exception {
        String id = createPost(author, false);

        mockMvc.perform(put(POSTS + "/" + id).with(as(author)).header(HttpHeaders.IF_MATCH, "\"0\"")
                        .contentType(MediaType.APPLICATION_JSON).content(body("Edited title", false, companyName)))
                .andExpect(status().isOk())
                .andExpect(header().string(HttpHeaders.ETAG, "\"1\""))
                .andExpect(jsonPath("$.title").value("Edited title"))
                .andExpect(jsonPath("$.version").value(1));
    }

    @Test
    void update_withStaleEtag_returns412() throws Exception {
        String id = createPost(author, false);
        update(id, author, "\"0\"").andExpect(status().isOk());

        // A second tab still holding version 0 tries to save
        update(id, author, "\"0\"")
                .andExpect(status().isPreconditionFailed())
                .andExpect(jsonPath("$.code").value("STALE_VERSION"));
    }

    @Test
    void update_withoutIfMatch_returns428() throws Exception {
        String id = createPost(author, false);

        mockMvc.perform(put(POSTS + "/" + id).with(as(author))
                        .contentType(MediaType.APPLICATION_JSON).content(body("No precondition", false, companyName)))
                .andExpect(status().isPreconditionRequired())
                .andExpect(jsonPath("$.code").value("PRECONDITION_REQUIRED"));
    }

    @Test
    void update_byAnotherUser_returns403_butAdminMayEdit() throws Exception {
        String id = createPost(author, false);

        update(id, otherUser, "\"0\"")
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.code").value("POST_FORBIDDEN"));

        mockMvc.perform(put(POSTS + "/" + id).with(asAdmin()).header(HttpHeaders.IF_MATCH, "\"0\"")
                        .contentType(MediaType.APPLICATION_JSON).content(body("Moderated", false, companyName)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.title").value("Moderated"));
    }

    // ---------------------------------------------------------------- delete

    @Test
    void delete_byAuthor_returns204_andPostIsGone() throws Exception {
        String id = createPost(author, false);

        mockMvc.perform(delete(POSTS + "/" + id).with(as(otherUser)))
                .andExpect(status().isForbidden());

        mockMvc.perform(delete(POSTS + "/" + id).with(as(author)))
                .andExpect(status().isNoContent());

        mockMvc.perform(get(POSTS + "/" + id))
                .andExpect(status().isNotFound());
    }

    // ---------------------------------------------------------------- helpers

    private org.springframework.test.web.servlet.ResultActions update(String id, User user, String ifMatch) throws Exception {
        return mockMvc.perform(put(POSTS + "/" + id).with(as(user)).header(HttpHeaders.IF_MATCH, ifMatch)
                .contentType(MediaType.APPLICATION_JSON).content(body("Updated " + UUID.randomUUID(), false, companyName)));
    }

    private String createPost(User user, boolean anonymous) throws Exception {
        String response = mockMvc.perform(post(POSTS).with(as(user)).contentType(MediaType.APPLICATION_JSON)
                        .content(body("Interview at " + companyName, anonymous, companyName)))
                .andExpect(status().isCreated())
                .andExpect(header().string(HttpHeaders.LOCATION, endsWith("")))
                .andReturn().getResponse().getContentAsString();
        return JsonPath.read(response, "$.id");
    }

    private User newUser(String name) {
        return userRepository.saveAndFlush(new User(name.toLowerCase() + "-" + UUID.randomUUID() + "@example.com", name));
    }

    private static RequestPostProcessor as(User user) {
        return jwt().jwt(token -> token.subject(user.getId().toString()).claim("roles", List.of("USER")));
    }

    private static RequestPostProcessor asAdmin() {
        return jwt().jwt(token -> token.subject(UUID.randomUUID().toString()).claim("roles", List.of("ADMIN")));
    }

    private static String body(String title, boolean anonymous, String company) {
        return """
                {
                  "company": "%s",
                  "role": "SDE 1",
                  "postType": "INTERVIEW_EXPERIENCE",
                  "title": "%s",
                  "content": "<p>Two DSA rounds</p><script>alert('xss')</script>",
                  "hiringType": "ON_CAMPUS",
                  "interviewMode": "ONLINE",
                  "interviewResult": "SELECTED",
                  "difficulty": "MEDIUM",
                  "rating": 4,
                  "interviewDate": "2026-10-15",
                  "salary": { "base": 2000000, "totalCtc": 2400000.50, "currency": "INR" },
                  "technologies": ["Java", "Spring Boot"],
                  "anonymous": %s,
                  "rounds": [
                    { "roundType": "ONLINE_ASSESSMENT", "experienceAndTips": "Practice arrays" },
                    { "roundType": "TECHNICAL_INTERVIEW", "questionsAsked": ["LRU cache"], "experienceAndTips": "Think aloud" }
                  ]
                }
                """.formatted(company, title, anonymous);
    }
}
