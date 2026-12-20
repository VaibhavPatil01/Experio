package com.experio.core.user;

import com.experio.core.TestcontainersConfiguration;
import com.experio.core.company.Company;
import com.experio.core.company.CompanyRepository;
import com.experio.core.post.Post;
import com.experio.core.post.PostDetails;
import com.experio.core.post.PostRepository;
import com.experio.core.post.PostType;
import com.experio.core.profile.ProfileService;
import com.jayway.jsonpath.JsonPath;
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

import java.time.Instant;
import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.containsString;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.jwt;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** People search, the company / role lists, and which profile fields stay private. */
@SpringBootTest
@AutoConfigureMockMvc
@Import(TestcontainersConfiguration.class)
class DirectoryApiIntegrationTest {

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private UserRepository userRepository;

    @Autowired
    private CompanyRepository companyRepository;

    @Autowired
    private PostRepository postRepository;

    @Autowired
    private ProfileService profileService;

    @MockitoBean
    private JavaMailSender mailSender;

    private final String tag = "zq" + UUID.randomUUID().toString().substring(0, 6);

    @Test
    void peopleSearch_matchesPartOfTheName_onlyVerifiedAccounts_pageByPage() throws Exception {
        for (String name : List.of("Asha " + tag + " Rao", "Ravi " + tag, "Meera " + tag.toUpperCase())) {
            user(name, true);
        }
        user("Hidden " + tag, false); // unverified: not listed
        user("Percent 100% " + tag, true);

        String first = mockMvc.perform(get("/api/v1/users").param("q", tag).param("limit", "2"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.items.length()").value(2))
                .andExpect(jsonPath("$.items[0].displayName").value("Asha " + tag + " Rao"))
                .andReturn().getResponse().getContentAsString();
        mockMvc.perform(get("/api/v1/users").param("q", tag).param("limit", "2").param("cursor", JsonPath.<String>read(first, "$.nextCursor")))
                .andExpect(jsonPath("$.items[*].displayName").value(org.hamcrest.Matchers.contains("Percent 100% " + tag, "Ravi " + tag)));

        // "%" is a literal character, not a wildcard; no email or other private data in the results
        mockMvc.perform(get("/api/v1/users").param("q", "100%"))
                .andExpect(jsonPath("$.items[*].displayName").value(org.hamcrest.Matchers.hasItem("Percent 100% " + tag)))
                .andExpect(jsonPath("$.items[0].email").doesNotExist());
        mockMvc.perform(get("/api/v1/users").param("q", "a")).andExpect(status().isBadRequest());
    }

    @Test
    void companiesAndRoles_areCountedFromPosts_mostWrittenAboutFirst() throws Exception {
        User author = user("Author " + tag, true);
        Company big = companyRepository.saveAndFlush(new Company("Big " + tag));
        Company small = companyRepository.saveAndFlush(new Company("Small " + tag));
        post(author, big, "Backend " + tag);
        post(author, big, "backend " + tag);
        post(author, small, "Frontend " + tag);

        mockMvc.perform(get("/api/v1/companies").param("q", tag))
                .andExpect(status().isOk())
                .andExpect(header().string(HttpHeaders.CACHE_CONTROL, containsString("max-age=60")))
                .andExpect(jsonPath("$[0].name").value("Big " + tag))
                .andExpect(jsonPath("$[0].postCount").value(2))
                .andExpect(jsonPath("$[1].name").value("Small " + tag));
        // Roles differing only in case are one role
        mockMvc.perform(get("/api/v1/roles").param("q", tag))
                .andExpect(jsonPath("$.length()").value(2))
                .andExpect(jsonPath("$[0].postCount").value(2));
        mockMvc.perform(get("/api/v1/companies/top")).andExpect(status().isOk());
    }

    @Test
    void personalAndJobSearchDetails_areOnlyEverShownToTheOwner() throws Exception {
        User user = user("Private " + tag, true);
        String body = """
                {"displayName":"Private %s",
                 "workExperience":[{"title":"SDE","company":"Acme","startDate":"2024-01","industry":"Fintech"}],
                 "personalDetails":{"dateOfBirth":"2000-05-17","nationality":"Indian","countriesOfResidency":["India"],
                                    "workPermitCountries":["India"],"speciallyAbled":false},
                 "jobSearch":{"currentAnnualSalary":1200000,"currency":"inr","noticePeriod":"30 days"}}
                """.formatted(tag);

        mockMvc.perform(put("/api/v1/users/me/profile").with(as(user)).header(HttpHeaders.IF_MATCH, "\"0\"")
                        .contentType(MediaType.APPLICATION_JSON).content(body))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.personalDetails.nationality").value("Indian"))
                .andExpect(jsonPath("$.jobSearch.currency").value("INR"))
                .andExpect(jsonPath("$.workExperience[0].industry").value("Fintech"));

        mockMvc.perform(get("/api/v1/users/" + user.getId() + "/profile"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.workExperience[0].industry").value("Fintech"))
                .andExpect(jsonPath("$.personalDetails").doesNotExist())
                .andExpect(jsonPath("$.jobSearch").doesNotExist());

        // A salary without a currency means nothing: rejected
        mockMvc.perform(put("/api/v1/users/me/profile").with(as(user)).header(HttpHeaders.IF_MATCH, "\"1\"")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"displayName\":\"x\",\"jobSearch\":{\"currentAnnualSalary\":5}}"))
                .andExpect(status().isBadRequest());
    }

    // ---------------------------------------------------------------- helpers

    private User user(String name, boolean verified) {
        User user = new User("dir-" + UUID.randomUUID() + "@example.com", name);
        if (verified) {
            user.markEmailVerified(Instant.now());
        }
        User saved = userRepository.saveAndFlush(user);
        profileService.createEmptyProfile(saved);
        return saved;
    }

    private void post(User author, Company company, String role) {
        PostDetails details = new PostDetails(role, PostType.DISCUSSION, "Rounds at " + company.getName(), "<p>x</p>", "x", null,
                null, null, null, null, null, null, null, null, null, null, null, null, null, null, false);
        postRepository.saveAndFlush(new Post(author, company, details, List.of()));
    }

    private static org.springframework.test.web.servlet.request.RequestPostProcessor as(User user) {
        return jwt().jwt(token -> token.subject(user.getId().toString()).claim("roles", List.of("USER")));
    }
}
