package com.experio.ai.resume;

import com.experio.ai.Await;
import com.experio.ai.FakeChatModel;
import com.experio.ai.FakeEmbeddingModel;
import com.experio.ai.IntegrationTest;
import com.experio.ai.quota.AiFeature;
import com.experio.ai.quota.AiQuota;
import com.experio.ai.quota.QuotaReservation;
import com.experio.ai.vector.VectorIndex;
import com.jayway.jsonpath.JsonPath;
import org.apache.kafka.clients.producer.ProducerRecord;
import org.junit.jupiter.api.Test;
import org.springframework.ai.chat.prompt.Prompt;
import org.springframework.ai.google.genai.GoogleGenAiChatOptions;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.kafka.core.KafkaTemplate;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.test.web.servlet.request.MockMultipartHttpServletRequestBuilder;
import org.springframework.test.web.servlet.request.RequestPostProcessor;

import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import static com.experio.ai.PostEvents.published;
import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.containsString;
import static org.hamcrest.Matchers.hasSize;
import static org.hamcrest.Matchers.not;
import static org.hamcrest.Matchers.nullValue;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.jwt;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.multipart;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * The resume analyzer end to end: multipart upload, text extraction, the PostgreSQL job queue and its
 * background worker, retrieval from Qdrant (fed through real Kafka events), the Redis quota. Only
 * Gemini is a fake; its failure modes are chosen by words in the target role.
 * <p>
 * Every test uses its own user and its own rare word {@code w}.
 */
@IntegrationTest
class ResumeApiIntegrationTest {

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private KafkaTemplate<String, String> kafkaTemplate;

    @Autowired
    @Qualifier("postVectors")
    private VectorIndex postVectors;

    @Autowired
    private FakeChatModel chatModel;

    @Autowired
    private AiQuota quota;

    @Autowired
    private JdbcClient jdbc;

    private final UUID user = UUID.randomUUID();
    private final String w = "w" + UUID.randomUUID().toString().replace("-", "").substring(0, 10);
    /** Built once: every PDF save gets a new random document id, so two builds are two different files. */
    private final byte[] resumePdf = Resumes.pdf(Resumes.lines(w));

    // ---------------------------------------------------------------- the happy path

    @Test
    void anUpload_isAcceptedAtOnce_andAnalyzedInTheBackground() throws Exception {
        UUID post = UUID.randomUUID();
        index(published(post, UUID.randomUUID(), "Backend rounds " + w, "backend engineer interview " + w + " kafka java"));

        String id = id(upload(pdf(), "Backend Engineer " + w, "Initech", null)
                .andExpect(status().isAccepted())
                .andExpect(header().string(HttpHeaders.LOCATION, containsString("/api/v1/ai/resume/analyses/")))
                .andExpect(jsonPath("$.status").value("PENDING"))
                .andExpect(jsonPath("$.fileName").value("resume.pdf"))
                .andExpect(jsonPath("$.target.role").value("Backend Engineer " + w))
                .andExpect(jsonPath("$.report").value(nullValue())));

        awaitStatus(id, "COMPLETED");

        mockMvc.perform(get("/api/v1/ai/resume/analyses/{id}", id).with(as(user)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.report.summary").value(containsString("solid backend resume")))
                // 150 and -5 from the model are clamped
                .andExpect(jsonPath("$.report.scores.overall").value(100))
                .andExpect(jsonPath("$.report.scores.technicalSkills").value(0))
                .andExpect(jsonPath("$.report.strengths", hasSize(1)))
                .andExpect(jsonPath("$.report.skillGaps[0].level").value("MISSING"))
                // [1, 42]: only the source that was really in the prompt survives
                .andExpect(jsonPath("$.report.recommendations[0].sources", hasSize(1)))
                .andExpect(jsonPath("$.report.recommendations[0].basis").value("PLATFORM"))
                // a PLATFORM claim with only a made-up source becomes general advice
                .andExpect(jsonPath("$.report.recommendations[1].basis").value("GENERAL"))
                // the rewrite of an invented sentence is dropped
                .andExpect(jsonPath("$.report.rewrites", hasSize(1)))
                .andExpect(jsonPath("$.report.rewrites[0].original").value("built a payments service in java"))
                .andExpect(jsonPath("$.citedPosts", hasSize(1)))
                .andExpect(jsonPath("$.citedPosts[0].number").value(1))
                .andExpect(jsonPath("$.citedPosts[0].postId").value(post.toString()))
                .andExpect(jsonPath("$.errorCode").value(nullValue()))
                .andExpect(jsonPath("$.completedAt").isNotEmpty())
                // the extracted resume text never leaves the service
                .andExpect(content().string(not(containsString("Asha Kulkarni"))));

        // Gemini was asked for JSON in our schema, with the defaults otherwise intact
        Prompt prompt = reportPrompts("Backend Engineer " + w).getLast();
        GoogleGenAiChatOptions options = (GoogleGenAiChatOptions) prompt.getOptions();
        assertThat(options.getResponseMimeType()).isEqualTo("application/json");
        assertThat(options.getResponseSchema()).contains("atsReadiness", "recommendations");
        assertThat(options.getTemperature()).isEqualTo(0.2);
        assertThat(FakeChatModel.lastUserText(prompt))
                .contains("Company: Initech", "No job description was given.", "<source id=\"1\">", w)
                .contains("Built a payments service in Java and Spring Boot");

        assertThat(row(id)).containsEntry("model", FakeChatModel.MODEL).containsEntry("prompt_tokens", 1500)
                .containsEntry("attempts", 1);
        quotaUsed(1);
    }

    @Test
    void docx_works_andTheClientsNameAndContentTypeAreNotTrusted() throws Exception {
        MockMultipartFile file = new MockMultipartFile("file", "C:\\fakepath\\My CV.pdf", "application/pdf",
                Resumes.docx(Resumes.lines(w)));

        String id = id(upload(file, "Java Developer " + w, null, "Spring Boot, PostgreSQL, Kafka " + w)
                .andExpect(status().isAccepted())
                .andExpect(jsonPath("$.fileName").value("My CV.pdf")));
        awaitStatus(id, "COMPLETED");

        assertThat(FakeChatModel.lastUserText(reportPrompts("Java Developer " + w).getLast()))
                .contains("<job_description>\nSpring Boot, PostgreSQL, Kafka " + w)
                .contains("Tools\tKafka\nMaven");
    }

    @Test
    void whenRetrievalIsDown_theAnalysisStillCompletes_withoutSources() throws Exception {
        String id = id(upload(pdf(), "Backend " + FakeEmbeddingModel.FAILING_WORD + " " + w, null, null)
                .andExpect(status().isAccepted()));

        awaitStatus(id, "COMPLETED");
        mockMvc.perform(get("/api/v1/ai/resume/analyses/{id}", id).with(as(user)))
                .andExpect(jsonPath("$.citedPosts", hasSize(0)))
                .andExpect(jsonPath("$.report.recommendations[0].basis").value("GENERAL"));
        assertThat(FakeChatModel.lastUserText(reportPrompts(w).getLast()))
                .contains("No interview experience on Experio matches this target.");
    }

    // ---------------------------------------------------------------- bad input costs nothing

    @Test
    void badRequests_areRejectedInTheRequest_beforeAnyQuotaIsUsed() throws Exception {
        upload(new MockMultipartFile("file", "resume.pdf", "application/pdf", "just text".getBytes()), "SDE", null, null)
                .andExpect(status().isUnsupportedMediaType())
                .andExpect(jsonPath("$.code").value("RESUME_TYPE_UNSUPPORTED"));
        upload(new MockMultipartFile("file", "scan.pdf", "application/pdf", Resumes.pdfWithoutText()), "SDE", null, null)
                .andExpect(status().isUnprocessableContent())
                .andExpect(jsonPath("$.code").value("RESUME_UNREADABLE"))
                .andExpect(jsonPath("$.detail").value(containsString("Scanned")));
        upload(new MockMultipartFile("file", "empty.pdf", "application/pdf", new byte[0]), "SDE", null, null)
                .andExpect(status().isUnprocessableContent());

        upload(pdf(), "   ", null, null).andExpect(status().isBadRequest());
        upload(pdf(), "x".repeat(101), null, null).andExpect(status().isBadRequest());
        upload(pdf(), "SDE", null, "x".repeat(5001)).andExpect(status().isBadRequest());
        mockMvc.perform(multipart("/api/v1/ai/resume/analyses").file(pdf()).with(as(user)))
                .andExpect(status().isBadRequest());
        mockMvc.perform(multipart("/api/v1/ai/resume/analyses").param("targetRole", "SDE").with(as(user)))
                .andExpect(status().isBadRequest());
        mockMvc.perform(multipart("/api/v1/ai/resume/analyses").file(pdf()).param("targetRole", "SDE"))
                .andExpect(status().isUnauthorized());

        quotaUsed(0);
        mockMvc.perform(get("/api/v1/ai/resume/analyses").with(as(user))).andExpect(jsonPath("$.items", hasSize(0)));
    }

    @Test
    void aDeletedAccount_cannotStartAnAnalysis_andPaysNoQuota() throws Exception {
        // As left behind by the account erase (its token stays valid for a few more minutes)
        jdbc.sql("INSERT INTO deleted_users (user_id, deleted_at) VALUES (:user, now())").param("user", user).update();

        upload(pdf(), "Backend Engineer", null, null)
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.code").value("ACCOUNT_DELETED"));

        quotaUsed(0);
        assertThat(jdbc.sql("SELECT count(*) FROM resume_analyses WHERE user_id = :user").param("user", user)
                .query(Long.class).single()).isZero();
    }

    @Test
    void aFailedAnalysis_canBeRetried_withTheSameTarget_andOnlyWhenItFailed() throws Exception {
        UUID failed = insertProcessing(3, null, "Backend Engineer " + w);
        jdbc.sql("UPDATE resume_analyses SET status = 'FAILED', error_code = 'AI_UNAVAILABLE', lease_until = NULL WHERE id = :id")
                .param("id", failed).update();

        String retried = id(mockMvc.perform(post("/api/v1/ai/resume/analyses/{id}/retry", failed).with(as(user)))
                .andExpect(status().is2xxSuccessful()));

        assertThat(retried).isNotEqualTo(failed.toString());
        assertThat(jdbc.sql("SELECT target_role FROM resume_analyses WHERE id = :id").param("id", UUID.fromString(retried))
                .query(String.class).single()).isEqualTo("Backend Engineer " + w);
        mockMvc.perform(post("/api/v1/ai/resume/analyses/{id}/retry", retried).with(as(user)))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("RESUME_ANALYSIS_NOT_FAILED"));
    }

    // ---------------------------------------------------------------- the same request again

    @Test
    void theSameRequestAgain_returnsTheSameAnalysis_andCostsNothing() throws Exception {
        String id = id(upload(pdf(), "Backend Engineer " + w, "Initech", null).andExpect(status().isAccepted()));

        // A double click, while the first one is still queued or running...
        upload(pdf(), "Backend Engineer " + w, "Initech", null)
                .andExpect(status().isOk()).andExpect(jsonPath("$.id").value(id));
        awaitStatus(id, "COMPLETED");
        // ...and later, with different spelling of the same target
        upload(pdf(), "  backend engineer " + w.toUpperCase() + " ", "INITECH", "  ")
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.id").value(id))
                .andExpect(jsonPath("$.status").value("COMPLETED"));

        // Another company is another analysis
        String other = id(upload(pdf(), "Backend Engineer " + w, "Globex", null).andExpect(status().isAccepted()));
        assertThat(other).isNotEqualTo(id);

        quotaUsed(2);
        // Gemini was asked once for the Initech target (matched on the <target> block: source posts
        // contain "Company: Initech" too)
        assertThat(reportPrompts("Role: Backend Engineer " + w + "\nCompany: Initech\n</target>")).hasSize(1);
    }

    // ---------------------------------------------------------------- failures

    @Test
    void aModelOutage_isRetried_thenFails_andTheQuotaIsRefunded() throws Exception {
        String id = id(upload(pdf(), "SDE " + FakeChatModel.RESUME_FAILS + " " + w, null, null)
                .andExpect(status().isAccepted()));

        awaitStatus(id, "FAILED");
        mockMvc.perform(get("/api/v1/ai/resume/analyses/{id}", id).with(as(user)))
                .andExpect(jsonPath("$.errorCode").value("AI_UNAVAILABLE"))
                .andExpect(jsonPath("$.report").value(nullValue()));
        assertThat(row(id)).containsEntry("attempts", 2);
        assertThat(reportPrompts(w)).hasSize(2);
        quotaUsed(0);

        // A failed analysis is not reused: the same request starts a new one
        upload(pdf(), "SDE " + FakeChatModel.RESUME_FAILS + " " + w, null, null)
                .andExpect(status().isAccepted())
                .andExpect(jsonPath("$.id").value(not(id)));
    }

    @Test
    void aFlakyModel_succeedsOnTheSecondAttempt() throws Exception {
        String id = id(upload(pdf(), "SDE " + FakeChatModel.RESUME_FLAKY + " " + w, null, null)
                .andExpect(status().isAccepted()));

        awaitStatus(id, "COMPLETED");
        assertThat(row(id)).containsEntry("attempts", 2).containsEntry("error_code", null);
        quotaUsed(1);
    }

    @Test
    void anAnswerThatIsNotAReport_failsAsInvalidOutput() throws Exception {
        String id = id(upload(pdf(), "SDE " + FakeChatModel.RESUME_GARBAGE + " " + w, null, null)
                .andExpect(status().isAccepted()));

        awaitStatus(id, "FAILED");
        mockMvc.perform(get("/api/v1/ai/resume/analyses/{id}", id).with(as(user)))
                .andExpect(jsonPath("$.errorCode").value("INVALID_AI_OUTPUT"));
        quotaUsed(0);
    }

    @Test
    void aHangingModelCall_isCutOff_soItCannotBlockAWorkerForever() throws Exception {
        int interruptedBefore = chatModel.interruptedCalls();
        String id = id(upload(pdf(), "SDE " + FakeChatModel.RESUME_HANGS + " " + w, null, null)
                .andExpect(status().isAccepted()));

        awaitStatus(id, "FAILED");
        mockMvc.perform(get("/api/v1/ai/resume/analyses/{id}", id).with(as(user)))
                .andExpect(jsonPath("$.errorCode").value("AI_UNAVAILABLE"));
        Await.until(() -> chatModel.interruptedCalls() >= interruptedBefore + 2);
        quotaUsed(0);
    }

    // ---------------------------------------------------------------- crashed workers (leases)

    @Test
    void aJobWhoseWorkerDied_isTakenOverWhenItsLeaseExpires() throws Exception {
        // Claimed once by an instance that crashed: PROCESSING, lease already over
        UUID orphan = insertProcessing(1, null, "Backend Engineer " + w);

        awaitStatus(orphan.toString(), "COMPLETED");
        assertThat(row(orphan.toString())).containsEntry("attempts", 2);
    }

    @Test
    void aJobWhoseWorkerDiedOnItsLastAttempt_isAbandoned_andRefunded() throws Exception {
        QuotaReservation paid = quota.reserve(user, AiFeature.RESUME);
        quotaUsed(1);
        UUID orphan = insertProcessing(2, paid.key(), "Backend Engineer " + w);

        awaitStatus(orphan.toString(), "FAILED");
        mockMvc.perform(get("/api/v1/ai/resume/analyses/{id}", orphan).with(as(user)))
                .andExpect(jsonPath("$.errorCode").value("ABANDONED"));
        quotaUsed(0);
        assertThat(reportPrompts(w)).isEmpty();
    }

    // ---------------------------------------------------------------- re-analyze, history, delete

    @Test
    void reanalyze_usesTheStoredResume_forAnotherTarget() throws Exception {
        String first = id(upload(pdf(), "Backend Engineer " + w, null, null).andExpect(status().isAccepted()));
        awaitStatus(first, "COMPLETED");

        String second = id(reanalyze(user, first, "{\"targetRole\":\"Data Engineer " + w + "\",\"targetCompany\":\"Globex\"}")
                .andExpect(status().isAccepted())
                .andExpect(jsonPath("$.fileName").value("resume.pdf"))
                .andExpect(jsonPath("$.target.company").value("Globex")));
        awaitStatus(second, "COMPLETED");
        assertThat(FakeChatModel.lastUserText(reportPrompts("Data Engineer " + w).getLast()))
                .contains("Company: Globex", "Built a payments service in Java and Spring Boot");

        // The original target again: that analysis already exists
        reanalyze(user, second, "{\"targetRole\":\"Backend Engineer " + w + "\"}")
                .andExpect(status().isOk()).andExpect(jsonPath("$.id").value(first));

        reanalyze(user, first, "{\"targetRole\":\"\"}").andExpect(status().isBadRequest());
        reanalyze(UUID.randomUUID(), first, "{\"targetRole\":\"Thief\"}")
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.code").value("RESUME_ANALYSIS_NOT_FOUND"));
        quotaUsed(2);
    }

    @Test
    void history_isNewestFirst_paged_privateAndDeletable() throws Exception {
        String older = id(upload(pdf(), "Backend Engineer " + w, null, null).andExpect(status().isAccepted()));
        String newer = id(upload(pdf(), "Data Engineer " + w, null, null).andExpect(status().isAccepted()));
        awaitStatus(older, "COMPLETED");

        String page1 = mockMvc.perform(get("/api/v1/ai/resume/analyses").param("limit", "1").with(as(user)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.items", hasSize(1)))
                .andExpect(jsonPath("$.items[0].id").value(newer))
                .andReturn().getResponse().getContentAsString();
        mockMvc.perform(get("/api/v1/ai/resume/analyses").param("limit", "1")
                        .param("cursor", JsonPath.<String>read(page1, "$.nextCursor")).with(as(user)))
                .andExpect(jsonPath("$.items[0].id").value(older))
                .andExpect(jsonPath("$.items[0].overallScore").value(100))
                .andExpect(jsonPath("$.items[0].targetRole").value("Backend Engineer " + w))
                .andExpect(jsonPath("$.nextCursor").value(nullValue()));
        mockMvc.perform(get("/api/v1/ai/resume/analyses").param("cursor", "garbage").with(as(user)))
                .andExpect(status().isBadRequest());

        UUID stranger = UUID.randomUUID();
        mockMvc.perform(get("/api/v1/ai/resume/analyses/{id}", older).with(as(stranger)))
                .andExpect(status().isNotFound());
        mockMvc.perform(delete("/api/v1/ai/resume/analyses/{id}", older).with(as(stranger)))
                .andExpect(status().isNotFound());

        mockMvc.perform(delete("/api/v1/ai/resume/analyses/{id}", older).with(as(user)))
                .andExpect(status().isNoContent());
        mockMvc.perform(get("/api/v1/ai/resume/analyses/{id}", older).with(as(user)))
                .andExpect(status().isNotFound());
        mockMvc.perform(delete("/api/v1/ai/resume/analyses/{id}", older).with(as(user)))
                .andExpect(status().isNotFound());
        assertThat(jdbc.sql("SELECT count(*) FROM resume_analyses WHERE id = :id")
                .param("id", UUID.fromString(older)).query(Long.class).single()).isZero();
    }

    @Test
    void theDailyLimit_stopsNewAnalyses_butNotRepeatsOfFinishedOnes() throws Exception {
        String first = id(upload(pdf(), "Role A " + w, null, null).andExpect(status().isAccepted()));
        for (String role : List.of("Role B ", "Role C ", "Role D ")) {
            upload(pdf(), role + w, null, null).andExpect(status().isAccepted());
        }

        upload(pdf(), "Role E " + w, null, null)
                .andExpect(status().isTooManyRequests())
                .andExpect(header().exists(HttpHeaders.RETRY_AFTER))
                .andExpect(jsonPath("$.code").value("DAILY_AI_QUOTA_EXCEEDED"))
                .andExpect(jsonPath("$.limit").value(4))
                .andExpect(jsonPath("$.detail").value(containsString("resume analyses")));
        // Already paid for: still available
        upload(pdf(), "Role A " + w, null, null).andExpect(status().isOk()).andExpect(jsonPath("$.id").value(first));

        mockMvc.perform(get("/api/v1/ai/resume/quota").with(as(user)))
                .andExpect(jsonPath("$.limit").value(4))
                .andExpect(jsonPath("$.used").value(4))
                .andExpect(jsonPath("$.remaining").value(0));
    }

    // ---------------------------------------------------------------- helpers

    private MockMultipartFile pdf() {
        return new MockMultipartFile("file", "resume.pdf", "application/pdf", resumePdf);
    }

    private ResultActions upload(MockMultipartFile file, String role, String company, String jobDescription)
            throws Exception {
        MockMultipartHttpServletRequestBuilder request = multipart("/api/v1/ai/resume/analyses").file(file);
        request.param("targetRole", role);
        if (company != null) {
            request.param("targetCompany", company);
        }
        if (jobDescription != null) {
            request.param("jobDescription", jobDescription);
        }
        return mockMvc.perform(request.with(as(user)));
    }

    private ResultActions reanalyze(UUID who, String id, String body) throws Exception {
        return mockMvc.perform(post("/api/v1/ai/resume/analyses/{id}/reanalyze", id).with(as(who))
                .contentType(MediaType.APPLICATION_JSON).content(body));
    }

    private static String id(ResultActions result) throws Exception {
        return JsonPath.read(result.andReturn().getResponse().getContentAsString(), "$.id");
    }

    private void awaitStatus(String id, String expected) {
        Await.until(() -> expected.equals(jdbc.sql("SELECT status FROM resume_analyses WHERE id = :id")
                .param("id", UUID.fromString(id)).query(String.class).single()));
    }

    private Map<String, Object> row(String id) {
        return jdbc.sql("SELECT attempts, model, prompt_tokens, error_code FROM resume_analyses WHERE id = :id")
                .param("id", UUID.fromString(id)).query().singleRow();
    }

    private void quotaUsed(int used) throws Exception {
        mockMvc.perform(get("/api/v1/ai/resume/quota").with(as(user)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.used").value(used));
    }

    private List<Prompt> reportPrompts(String marker) {
        return chatModel.reportPromptsContaining(marker);
    }

    /** A row exactly as a worker leaves it when its instance dies mid-analysis. */
    private UUID insertProcessing(int attempts, String quotaKey, String role) {
        UUID id = UUID.randomUUID();
        OffsetDateTime past = OffsetDateTime.now(ZoneOffset.UTC).minusMinutes(5);
        jdbc.sql("""
                        INSERT INTO resume_analyses (id, user_id, status, resume_sha256, resume_text, target_role,
                            input_fingerprint, attempts, lease_until, quota_key, created_at, updated_at)
                        VALUES (:id, :user, 'PROCESSING', :sha, :text, :role, :fingerprint, :attempts, :lease, :quotaKey,
                            :created, :created)
                        """)
                .param("id", id)
                .param("user", user)
                .param("sha", "a".repeat(64))
                .param("text", String.join("\n", Resumes.lines(w)))
                .param("role", role)
                .param("fingerprint", id.toString().replace("-", "") + "0".repeat(32))
                .param("attempts", attempts)
                .param("lease", past.plusMinutes(2))
                .param("quotaKey", quotaKey)
                .param("created", past)
                .update();
        return id;
    }

    private void index(ProducerRecord<String, String> event) {
        kafkaTemplate.send(event).join();
        UUID postId = UUID.fromString(event.key());
        Await.until(() -> postVectors.vectorOf(postId).isPresent());
    }

    private static RequestPostProcessor as(UUID user) {
        return jwt().jwt(token -> token.subject(user.toString()).claim("roles", List.of("USER")));
    }
}
