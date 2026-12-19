package com.experio.core.profile;

import com.experio.core.TestcontainersConfiguration;
import com.experio.core.auth.RegistrationService;
import com.experio.core.company.Company;
import com.experio.core.company.CompanyRepository;
import com.experio.core.post.Post;
import com.experio.core.post.PostDetails;
import com.experio.core.post.PostRepository;
import com.experio.core.post.PostType;
import com.experio.core.user.User;
import com.jayway.jsonpath.JsonPath;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Import;
import org.springframework.dao.DataAccessException;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.mail.javamail.JavaMailSender;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.context.event.ApplicationEvents;
import org.springframework.test.context.event.RecordApplicationEvents;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import org.springframework.test.web.servlet.request.RequestPostProcessor;

import java.time.YearMonth;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.jwt;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest
@AutoConfigureMockMvc
@RecordApplicationEvents
@Import(TestcontainersConfiguration.class)
class ProfileApiIntegrationTest {

    private static final String MY_PROFILE = "/api/v1/users/me/profile";

    private static final String FULL_PROFILE = """
            {
              "displayName": "  Alice Sharma ",
              "headline": "SDE-1 @ Acme",
              "about": "I like distributed systems.",
              "location": "Pune",
              "phone": "+91 98765 43210",
              "experienceYears": 1,
              "experienceMonths": 6,
              "skills": ["Java", " Spring ", "Java", ""],
              "preferredRoles": ["Backend Engineer"],
              "preferredLocations": ["Bengaluru"],
              "socialLinks": ["https://github.com/alice"],
              "education": [{"degree": "B.E.", "institution": "GSMCOE", "fieldOfStudy": "Computer",
                             "startYear": 2019, "endYear": 2023, "grade": "8.9 CGPA"}],
              "workExperience": [{"title": "SDE-1", "company": "Acme", "employmentType": "FULL_TIME",
                                  "startDate": "2023-07", "endDate": null, "description": "Payments team"}],
              "certifications": [{"name": "AWS CCP", "issuer": "AWS", "issuedOn": "2024-01",
                                  "credentialUrl": "https://aws.example.com/c/123"}],
              "projects": [{"title": "Experio", "description": "Interview experiences", "url": "https://experio.example.com"}],
              "awards": [{"title": "Hackathon winner"}],
              "languages": [{"language": "English", "proficiency": "PROFICIENT", "read": true, "speak": true}]
            }
            """;

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private RegistrationService registrationService;

    @Autowired
    private PostRepository postRepository;

    @Autowired
    private CompanyRepository companyRepository;

    @Autowired
    private JdbcTemplate jdbc;

    @Autowired
    private ApplicationEvents applicationEvents;

    @MockitoBean
    private JavaMailSender mailSender;

    private User alice;
    private User bob;

    @BeforeEach
    void setUp() {
        alice = verifiedUser("Alice");
        bob = verifiedUser("Bob");
    }

    // ---------------------------------------------------------------- owner view

    @Test
    void registration_createsAnEmptyProfile_readableByTheOwner() throws Exception {
        mockMvc.perform(get(MY_PROFILE).with(as(alice)))
                .andExpect(status().isOk())
                .andExpect(header().string(HttpHeaders.ETAG, "\"0\""))
                .andExpect(jsonPath("$.userId").value(alice.getId().toString()))
                .andExpect(jsonPath("$.email").value(alice.getEmail()))
                .andExpect(jsonPath("$.displayName").value("Alice"))
                .andExpect(jsonPath("$.experienceYears").value(0))
                .andExpect(jsonPath("$.skills.length()").value(0))
                .andExpect(jsonPath("$.education.length()").value(0));
    }

    @Test
    void replace_storesTheWholeProfile_normalizesIt_bumpsTheVersion_andPublishesAnEvent() throws Exception {
        replace(alice, "\"0\"", FULL_PROFILE)
                .andExpect(status().isOk())
                .andExpect(header().string(HttpHeaders.ETAG, "\"1\""))
                .andExpect(jsonPath("$.displayName").value("Alice Sharma"))
                .andExpect(jsonPath("$.skills").value(org.hamcrest.Matchers.contains("Java", "Spring")))
                .andExpect(jsonPath("$.experienceYears").value(1))
                .andExpect(jsonPath("$.experienceMonths").value(6));

        // Read back through a fresh request: proves the JSONB round trip, not just the in-memory entity
        mockMvc.perform(get(MY_PROFILE).with(as(alice)))
                .andExpect(status().isOk())
                .andExpect(header().string(HttpHeaders.ETAG, "\"1\""))
                .andExpect(jsonPath("$.phone").value("+91 98765 43210"))
                .andExpect(jsonPath("$.education[0].institution").value("GSMCOE"))
                .andExpect(jsonPath("$.education[0].yearRangeValid").doesNotExist())
                .andExpect(jsonPath("$.workExperience[0].startDate").value("2023-07"))
                .andExpect(jsonPath("$.workExperience[0].endDate").doesNotExist())
                .andExpect(jsonPath("$.certifications[0].issuedOn").value("2024-01"))
                .andExpect(jsonPath("$.awards[0].description").doesNotExist())
                .andExpect(jsonPath("$.languages[0].read").value(true))
                .andExpect(jsonPath("$.languages[0].write").value(false));

        assertThat(jdbc.queryForObject("SELECT display_name FROM users WHERE id = ?", String.class, alice.getId()))
                .isEqualTo("Alice Sharma");
        assertThat(jdbc.queryForObject(
                "SELECT education -> 0 ->> 'degree' FROM user_profiles WHERE user_id = ?", String.class, alice.getId()))
                .isEqualTo("B.E.");

        assertThat(applicationEvents.stream(ProfileUpdatedEvent.class)).singleElement().satisfies(event -> {
            assertThat(event.userId()).isEqualTo(alice.getId());
            assertThat(event.version()).isEqualTo(1);
            // What ai-service needs to match posts to this user ...
            assertThat(event.profile().skills()).containsExactly("Java", "Spring");
            assertThat(event.profile().experienceMonths()).isEqualTo(18);
            assertThat(event.profile().workExperience())
                    .containsExactly(new ProfileSnapshot.Work("SDE-1", "Acme", "Payments team"));
            assertThat(event.profile().education()).containsExactly(new ProfileSnapshot.Study("B.E.", "Computer"));
            assertThat(event.profile().certifications()).containsExactly("AWS CCP");
        });
        // ... and nothing private: contact details never leave core-service
        assertThat(jdbc.queryForObject(
                "SELECT payload::text FROM outbox_events WHERE aggregate_id = ? AND event_type = 'profile.updated.v1'",
                String.class, alice.getId()))
                .doesNotContain("98765", "github.com", "Pune", "8.9 CGPA");
    }

    @Test
    void replace_isAFullReplacement_soLeftOutFieldsAreCleared() throws Exception {
        replace(alice, "\"0\"", FULL_PROFILE).andExpect(status().isOk());

        replace(alice, "\"1\"", "{\"displayName\":\"Alice\",\"headline\":\"Now at Globex\"}")
                .andExpect(status().isOk())
                .andExpect(header().string(HttpHeaders.ETAG, "\"2\""))
                .andExpect(jsonPath("$.headline").value("Now at Globex"))
                .andExpect(jsonPath("$.phone").doesNotExist())
                .andExpect(jsonPath("$.skills.length()").value(0))
                .andExpect(jsonPath("$.workExperience.length()").value(0));
    }

    @Test
    void replace_needsTheCurrentVersionInIfMatch() throws Exception {
        String body = "{\"displayName\":\"Alice\"}";

        replace(alice, null, body)
                .andExpect(status().isPreconditionRequired())
                .andExpect(jsonPath("$.code").value("PRECONDITION_REQUIRED"));

        replace(alice, "\"7\"", body)
                .andExpect(status().isPreconditionFailed())
                .andExpect(jsonPath("$.code").value("STALE_VERSION"));

        replace(alice, "W/\"0\"", body).andExpect(status().isOk());

        // A second tab still holding version 0 must not overwrite the first tab's save
        replace(alice, "\"0\"", "{\"displayName\":\"Overwritten\"}")
                .andExpect(status().isPreconditionFailed());
    }

    @Test
    void replace_rejectsInvalidInput_withOneErrorPerField() throws Exception {
        String future = YearMonth.now().plusMonths(2).toString();
        String body = """
                {
                  "displayName": "   ",
                  "phone": "call me maybe",
                  "experienceMonths": 12,
                  "socialLinks": ["javascript:alert(document.cookie)"],
                  "education": [{"degree": "B.E.", "institution": "GSMCOE", "startYear": 2023, "endYear": 2019}],
                  "workExperience": [{"title": "SDE", "company": "Acme", "startDate": "%s"}],
                  "languages": [null]
                }
                """.formatted(future);

        String response = replace(alice, "\"0\"", body)
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("VALIDATION_FAILED"))
                .andReturn().getResponse().getContentAsString();

        Map<String, String> errors = JsonPath.read(response, "$.errors");
        assertThat(errors).containsKeys(
                "displayName", "phone", "experienceMonths", "socialLinks[0]",
                "education[0].yearRangeValid", "workExperience[0].startDate", "languages[0]");

        // Nothing was written
        mockMvc.perform(get(MY_PROFILE).with(as(alice)))
                .andExpect(header().string(HttpHeaders.ETAG, "\"0\""));
    }

    @Test
    void ownProfileEndpoints_requireAuthentication() throws Exception {
        mockMvc.perform(get(MY_PROFILE)).andExpect(status().isUnauthorized());
        mockMvc.perform(put(MY_PROFILE).contentType(MediaType.APPLICATION_JSON).content("{}"))
                .andExpect(status().isUnauthorized());
    }

    // ---------------------------------------------------------------- public view

    @Test
    void publicProfile_isOpenToEveryone_butHidesPrivateFields_andAnonymousActivity() throws Exception {
        replace(alice, "\"0\"", FULL_PROFILE).andExpect(status().isOk());

        Post publicPost = newPost(alice, false);
        Post anonymousPost = newPost(alice, true);
        jdbc.update("UPDATE posts SET upvote_count = 5, view_count = 40 WHERE id = ?", publicPost.getId());
        jdbc.update("UPDATE posts SET upvote_count = 7, view_count = 90 WHERE id = ?", anonymousPost.getId());

        Post bobsPost = newPost(bob, false);
        addComment(alice, bobsPost, false);       // counts
        addComment(alice, publicPost, false);     // counts
        addComment(alice, anonymousPost, false);  // shown anonymously on her own anonymous post: hidden
        addComment(alice, bobsPost, true);        // deleted: hidden

        mockMvc.perform(get("/api/v1/users/" + alice.getId() + "/profile"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.displayName").value("Alice Sharma"))
                .andExpect(jsonPath("$.memberSince").exists())
                .andExpect(jsonPath("$.headline").value("SDE-1 @ Acme"))
                .andExpect(jsonPath("$.workExperience[0].company").value("Acme"))
                .andExpect(jsonPath("$.email").doesNotExist())
                .andExpect(jsonPath("$.phone").doesNotExist())
                .andExpect(jsonPath("$.preferredRoles").doesNotExist())
                .andExpect(jsonPath("$.version").doesNotExist())
                .andExpect(jsonPath("$.stats.postCount").value(1))
                .andExpect(jsonPath("$.stats.upvotesReceived").value(5))
                .andExpect(jsonPath("$.stats.postViews").value(40))
                .andExpect(jsonPath("$.stats.commentCount").value(2));
    }

    @Test
    void publicProfile_isNotFound_forUnknownAndUnverifiedUsers() throws Exception {
        mockMvc.perform(get("/api/v1/users/" + UUID.randomUUID() + "/profile"))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.code").value("USER_NOT_FOUND"));

        User unverified = registrationService.register(uniqueEmail("ghost"), "Ghost", "S3cret!pass");
        mockMvc.perform(get("/api/v1/users/" + unverified.getId() + "/profile"))
                .andExpect(status().isNotFound());
    }

    @Test
    void database_onlyAcceptsArraysInTheJsonColumns() {
        assertThatThrownBy(() -> jdbc.update(
                "UPDATE user_profiles SET education = '{\"degree\": \"B.E.\"}'::jsonb WHERE user_id = ?", alice.getId()))
                .isInstanceOf(DataAccessException.class)
                .hasMessageContaining("ck_user_profiles_json_arrays");
    }

    // ---------------------------------------------------------------- helpers

    private ResultActions replace(User user, String ifMatch, String body) throws Exception {
        MockHttpServletRequestBuilder request = put(MY_PROFILE).with(as(user))
                .contentType(MediaType.APPLICATION_JSON).content(body);
        if (ifMatch != null) {
            request.header(HttpHeaders.IF_MATCH, ifMatch);
        }
        return mockMvc.perform(request);
    }

    /** Registers through the real sign-up use case (which also creates the profile), then verifies the email. */
    private User verifiedUser(String name) {
        User user = registrationService.register(uniqueEmail(name), name, "S3cret!pass");
        jdbc.update("UPDATE users SET email_verified_at = now() WHERE id = ?", user.getId());
        return user;
    }

    private static String uniqueEmail(String name) {
        return name.toLowerCase() + "-" + UUID.randomUUID() + "@example.com";
    }

    private Post newPost(User author, boolean anonymous) {
        Company company = companyRepository.saveAndFlush(new Company("Profiles " + UUID.randomUUID().toString().substring(0, 8)));
        PostDetails details = new PostDetails("SDE", PostType.DISCUSSION, "Discuss", "<p>x</p>", "x", null,
                null, null, null, null, null, null, null, null, null, null, null, null, null, null, anonymous);
        return postRepository.saveAndFlush(new Post(author, company, details, List.of()));
    }

    private void addComment(User author, Post post, boolean deleted) {
        jdbc.update("INSERT INTO comments (id, post_id, author_id, content, deleted_at) VALUES (?, ?, ?, ?, ?)",
                UUID.randomUUID(), post.getId(), author.getId(),
                deleted ? null : "hello", deleted ? java.sql.Timestamp.from(java.time.Instant.now()) : null);
    }

    private static RequestPostProcessor as(User user) {
        return jwt().jwt(token -> token.subject(user.getId().toString()).claim("roles", List.of("USER")));
    }
}
