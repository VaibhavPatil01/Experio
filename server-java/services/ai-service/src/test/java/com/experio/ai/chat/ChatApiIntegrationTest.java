package com.experio.ai.chat;

import com.experio.ai.Await;
import com.experio.ai.FakeChatModel;
import com.experio.ai.IntegrationTest;
import com.experio.ai.vector.VectorIndex;
import com.jayway.jsonpath.JsonPath;
import org.apache.kafka.clients.producer.ProducerRecord;
import org.junit.jupiter.api.Test;
import org.springframework.ai.chat.messages.Message;
import org.springframework.ai.chat.messages.MessageType;
import org.springframework.ai.chat.prompt.Prompt;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.kafka.core.KafkaTemplate;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import org.springframework.test.web.servlet.request.RequestPostProcessor;

import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import static com.experio.ai.PostEvents.published;
import static com.experio.ai.UserEvents.profileUpdated;
import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.containsString;
import static org.hamcrest.Matchers.hasSize;
import static org.hamcrest.Matchers.nullValue;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.jwt;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.request;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * The RAG chat end to end: real PostgreSQL (sessions, messages), Redis (quota), Qdrant (sources, fed
 * through real Kafka events) and an SSE response. Only Gemini is a fake.
 * <p>
 * Every test uses its own user and its own rare word {@code w}, so tests never see each other's data.
 */
@IntegrationTest
class ChatApiIntegrationTest {

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private KafkaTemplate<String, String> kafkaTemplate;

    @Autowired
    @Qualifier("postVectors")
    private VectorIndex postVectors;

    @Autowired
    @Qualifier("userVectors")
    private VectorIndex userVectors;

    @Autowired
    private FakeChatModel chatModel;

    @Autowired
    private ChatSessionService sessionService;

    @Autowired
    private ChatResponder responder;

    @Autowired
    private JdbcClient jdbc;

    @Autowired
    private ChatBinPurger binPurger;

    private final UUID user = UUID.randomUUID();
    private final String w = "w" + UUID.randomUUID().toString().replace("-", "").substring(0, 10);

    // ---------------------------------------------------------------- conversations

    @Test
    void conversations_canBeCreatedListedRenamedPinnedAndSearched() throws Exception {
        String first = createSession(null);
        String second = createSession("Amazon prep " + w);

        mockMvc.perform(get("/api/v1/ai/chat/sessions/{id}", first).with(as(user)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.title").value(nullValue()))
                .andExpect(jsonPath("$.pinned").value(false));

        // Newest activity first...
        mockMvc.perform(get("/api/v1/ai/chat/sessions").with(as(user)))
                .andExpect(jsonPath("$.items[0].id").value(second))
                .andExpect(jsonPath("$.items[1].id").value(first));

        // ...but pinned beats recent
        mockMvc.perform(patch("/api/v1/ai/chat/sessions/{id}", first).with(as(user))
                        .contentType(MediaType.APPLICATION_JSON).content("{\"pinned\":true,\"title\":\"  Graphs  \"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.title").value("Graphs"))
                .andExpect(jsonPath("$.pinned").value(true));
        String page1 = mockMvc.perform(get("/api/v1/ai/chat/sessions").param("limit", "1").with(as(user)))
                .andExpect(jsonPath("$.items", hasSize(1)))
                .andExpect(jsonPath("$.items[0].id").value(first))
                .andReturn().getResponse().getContentAsString();
        mockMvc.perform(get("/api/v1/ai/chat/sessions").param("limit", "1")
                        .param("cursor", JsonPath.<String>read(page1, "$.nextCursor")).with(as(user)))
                .andExpect(jsonPath("$.items[0].id").value(second))
                .andExpect(jsonPath("$.nextCursor").value(nullValue()));

        // Title search is case-insensitive, and "%" is a literal character, not a wildcard
        mockMvc.perform(get("/api/v1/ai/chat/sessions").param("q", "AMAZON PREP").with(as(user)))
                .andExpect(jsonPath("$.items", hasSize(1)))
                .andExpect(jsonPath("$.items[0].id").value(second));
        mockMvc.perform(get("/api/v1/ai/chat/sessions").param("q", "%").with(as(user)))
                .andExpect(jsonPath("$.items", hasSize(0)));
    }

    @Test
    void conversations_validateTheirInput() throws Exception {
        String session = createSession(null);

        mockMvc.perform(patch("/api/v1/ai/chat/sessions/{id}", session).with(as(user))
                .contentType(MediaType.APPLICATION_JSON).content("{}")).andExpect(status().isBadRequest());
        mockMvc.perform(patch("/api/v1/ai/chat/sessions/{id}", session).with(as(user))
                .contentType(MediaType.APPLICATION_JSON).content("{\"title\":\"   \"}")).andExpect(status().isBadRequest());
        mockMvc.perform(get("/api/v1/ai/chat/sessions").param("cursor", "not-a-cursor").with(as(user)))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("INVALID_CURSOR"));
        mockMvc.perform(ask(session, "   ")).andExpect(status().isBadRequest());
        mockMvc.perform(ask(session, "x".repeat(4001))).andExpect(status().isBadRequest());
    }

    @Test
    void someoneElsesConversation_looksExactlyLikeOneThatDoesNotExist() throws Exception {
        String session = createSession("mine");
        UUID stranger = UUID.randomUUID();

        mockMvc.perform(get("/api/v1/ai/chat/sessions/{id}", session).with(as(stranger)))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.code").value("CHAT_SESSION_NOT_FOUND"));
        mockMvc.perform(get("/api/v1/ai/chat/sessions/{id}/messages", session).with(as(stranger)))
                .andExpect(status().isNotFound());
        mockMvc.perform(ask(stranger, session, "hello")).andExpect(status().isNotFound());
        mockMvc.perform(delete("/api/v1/ai/chat/sessions/{id}", session).with(as(stranger)))
                .andExpect(status().isNotFound());
        mockMvc.perform(get("/api/v1/ai/chat/sessions").with(as(stranger)))
                .andExpect(jsonPath("$.items", hasSize(0)));

        mockMvc.perform(get("/api/v1/ai/chat/sessions")).andExpect(status().isUnauthorized());
    }

    @Test
    void aDeletedConversation_isHidden_andItsMessagesGoWhenTheBinIsPurged() throws Exception {
        String session = createSession(null);
        stream(session, "hello " + w);

        mockMvc.perform(delete("/api/v1/ai/chat/sessions/{id}", session).with(as(user))).andExpect(status().isNoContent());

        mockMvc.perform(get("/api/v1/ai/chat/sessions/{id}", session).with(as(user))).andExpect(status().isNotFound());
        mockMvc.perform(get("/api/v1/ai/chat/sessions/{id}/messages", session).with(as(user))).andExpect(status().isNotFound());

        jdbc.sql("UPDATE chat_sessions SET deleted_at = now() - interval '31 days' WHERE id = :id")
                .param("id", UUID.fromString(session)).update();
        binPurger.purge();
        assertThat(jdbc.sql("SELECT count(*) FROM chat_messages WHERE session_id = :id")
                .param("id", UUID.fromString(session)).query(Long.class).single()).isZero();
    }

    // ---------------------------------------------------------------- answers

    @Test
    void ask_streamsTheAnswer_citesOnlyRealSources_andSavesBothMessages() throws Exception {
        UUID post = UUID.randomUUID();
        index(published(post, UUID.randomUUID(), "Graph rounds " + w, "graph bfs dijkstra " + w + " onsite"));
        String session = createSession(null);

        List<Sse> events = stream(session, "How to prepare graph bfs dijkstra " + w + "?");

        assertThat(events).extracting(Sse::event).containsExactly("start", "delta", "delta", "delta", "done");
        Sse start = events.getFirst();
        assertThat(start.read("$.sessionId", String.class)).isEqualTo(session);
        assertThat(start.read("$.question.role", String.class)).isEqualTo("USER");
        assertThat(start.read("$.quotaRemaining", Integer.class)).isEqualTo(4);

        String streamedText = events.stream().filter(e -> e.event().equals("delta"))
                .map(e -> e.read("$.text", String.class)).reduce("", String::concat);
        Sse done = events.getLast();
        assertThat(done.read("$.answer.content", String.class)).isEqualTo(streamedText).contains("[Source 99]");
        assertThat(done.read("$.answer.status", String.class)).isEqualTo("COMPLETED");
        // [Source 1] is real; [Source 99] was invented by the model and is dropped
        List<Map<String, Object>> citations = done.read("$.answer.citations", List.class);
        assertThat(citations).hasSize(1);
        assertThat(citations.getFirst()).containsEntry("number", 1).containsEntry("postId", post.toString())
                .containsEntry("title", "Graph rounds " + w).doesNotContainKey("authorId");

        // The model saw the post's text as source 1
        Prompt prompt = chatModel.streamedPromptsContaining(w).getLast();
        assertThat(FakeChatModel.lastUserText(prompt)).contains("<source id=\"1\">").contains("dijkstra " + w);

        // Both messages are stored, and the conversation was named after the question
        mockMvc.perform(get("/api/v1/ai/chat/sessions/{id}/messages", session).with(as(user)))
                .andExpect(jsonPath("$.items", hasSize(2)))
                .andExpect(jsonPath("$.items[0].role").value("USER"))
                .andExpect(jsonPath("$.items[1].role").value("ASSISTANT"))
                .andExpect(jsonPath("$.items[1].citations[0].postId").value(post.toString()));
        mockMvc.perform(get("/api/v1/ai/chat/sessions/{id}", session).with(as(user)))
                .andExpect(jsonPath("$.title").value("How to prepare graph bfs dijkstra " + w + "?"));
        assertThat(jdbc.sql("SELECT prompt_tokens FROM chat_sessions WHERE id = :id")
                .param("id", UUID.fromString(session)).query(Long.class).single()).isEqualTo(120);
    }

    @Test
    void ask_answersFromGeneralKnowledge_whenNoPostMatches() throws Exception {
        String session = createSession(null);

        List<Sse> events = stream(session, "zq" + w + " xv" + w);

        assertThat(events.getLast().read("$.answer.citations", List.class)).isEmpty();
        assertThat(FakeChatModel.lastUserText(chatModel.streamedPromptsContaining(w).getLast()))
                .contains("No interview experience on Experio matches this question.");
    }

    @Test
    void ask_personalizesWithTheUsersProfile_andRemembersEarlierTurns() throws Exception {
        kafkaTemplate.send(profileUpdated(user, 1, "[\"Kotlin\",\"" + w + "\"]")).join();
        Await.until(() -> userVectors.textOf(user).isPresent());
        String session = createSession(null);

        stream(session, "first question " + w);
        stream(session, "second question " + w);

        Prompt second = chatModel.streamedPromptsContaining("second question " + w).getLast();
        List<Message> messages = second.getInstructions();
        assertThat(messages).extracting(Message::getMessageType)
                .containsExactly(MessageType.SYSTEM, MessageType.USER, MessageType.ASSISTANT, MessageType.USER);
        assertThat(messages.get(1).getText()).isEqualTo("first question " + w);
        assertThat(FakeChatModel.lastUserText(second)).containsSubsequence("<profile>", "Kotlin", "</profile>");
    }

    @Test
    void longConversations_areSummarized_andOnlyTheNewestMessagesAreSentWordForWord() throws Exception {
        String session = createSession(null);
        UUID sessionId = UUID.fromString(session);

        // Trigger 6, keep 2 (test settings): after the third answer, the first 4 messages are folded
        stream(session, "turn one " + w);
        stream(session, "turn two " + w);
        stream(session, "turn three " + w);
        Await.until(() -> summaryOf(sessionId) != null);
        assertThat(chatModel.summaryPromptsContaining("turn one " + w)).hasSize(1);

        stream(session, "turn four " + w);

        List<Message> messages = chatModel.streamedPromptsContaining("turn four " + w).getLast().getInstructions();
        // system, turn three + its answer (not summarized yet), then the new question
        assertThat(messages).hasSize(4);
        assertThat(messages.get(1).getText()).isEqualTo("turn three " + w);
        assertThat(messages.getLast().getText()).containsSubsequence("<summary>", "Summary #", "</summary>");
    }

    @Test
    void aFailingModel_endsTheStreamWithAnError_andRefundsTheQuota() throws Exception {
        String session = createSession(null);

        List<Sse> events = stream(session, FakeChatModel.FAIL_AT_ONCE + " " + w);

        assertThat(events).extracting(Sse::event).containsExactly("start", "error");
        assertThat(events.getLast().read("$.code", String.class)).isEqualTo("AI_UNAVAILABLE");
        assertThat(events.getLast().read("$.detail", String.class)).doesNotContain("503");
        mockMvc.perform(get("/api/v1/ai/chat/sessions/{id}/messages", session).with(as(user)))
                .andExpect(jsonPath("$.items", hasSize(1))); // the question only
        mockMvc.perform(get("/api/v1/ai/chat/quota").with(as(user)))
                .andExpect(jsonPath("$.used").value(0));
    }

    @Test
    void aModelFailingMidAnswer_keepsWhatWasWritten() throws Exception {
        String session = createSession(null);

        List<Sse> events = stream(session, FakeChatModel.FAIL_MIDWAY + " " + w);

        assertThat(events).extracting(Sse::event).containsExactly("start", "delta", "delta", "error");
        assertThat(events.getLast().read("$.partialAnswer.content", String.class)).isEqualTo("Partial answer ");
        assertThat(events.getLast().read("$.partialAnswer.status", String.class)).isEqualTo("FAILED");
        mockMvc.perform(get("/api/v1/ai/chat/quota").with(as(user))).andExpect(jsonPath("$.used").value(1));
    }

    @Test
    void aHangingModel_isGivenUpOnAfterTheIdleTimeout() throws Exception {
        String session = createSession(null);

        List<Sse> events = stream(session, FakeChatModel.HANG + " " + w);

        assertThat(events).extracting(Sse::event).containsExactly("start", "error");
    }

    @Test
    void aReaderWhoLeaves_stopsTheModel_andThePartialAnswerIsKeptAsStopped() {
        UUID sessionId = sessionService.create(user, null).id();
        ChatTurn turn = sessionService.begin(user, sessionId, FakeChatModel.ENDLESS + " " + w);
        int cancellationsBefore = chatModel.cancellations();

        // A reader that disconnects after three pieces of text
        responder.answer(turn, new ChatEventSink() {
            private int deltas;

            @Override
            public boolean send(String event, Object data) {
                return !event.equals(ChatResponder.DELTA) || ++deltas <= 3;
            }

            @Override
            public void complete() {
            }
        });

        assertThat(chatModel.cancellations()).as("the call to the model was cancelled").isEqualTo(cancellationsBefore + 1);
        Map<String, Object> answer = jdbc.sql("SELECT status, content FROM chat_messages WHERE session_id = :id AND role = 'ASSISTANT'")
                .param("id", sessionId).query().singleRow();
        assertThat(answer).containsEntry("status", "STOPPED");
        assertThat((String) answer.get("content")).startsWith("word0 word1 word2 word3");
    }

    @Test
    void theDailyQuota_isEnforcedBeforeTheStreamStarts() throws Exception {
        String session = createSession(null);
        for (int i = 0; i < 5; i++) {
            stream(session, "question " + i + " " + w);
        }

        mockMvc.perform(ask(session, "one too many " + w).accept(MediaType.TEXT_EVENT_STREAM))
                .andExpect(status().isTooManyRequests())
                .andExpect(header().exists(HttpHeaders.RETRY_AFTER))
                .andExpect(jsonPath("$.code").value("DAILY_AI_QUOTA_EXCEEDED"))
                .andExpect(jsonPath("$.limit").value(5));
        mockMvc.perform(get("/api/v1/ai/chat/quota").with(as(user)))
                .andExpect(jsonPath("$.limit").value(5))
                .andExpect(jsonPath("$.used").value(5))
                .andExpect(jsonPath("$.remaining").value(0))
                .andExpect(jsonPath("$.resetsAt").value(containsString("T00:00:00Z")));
        // The rejected question was not saved
        mockMvc.perform(get("/api/v1/ai/chat/sessions/{id}/messages", session).with(as(user)))
                .andExpect(jsonPath("$.items", hasSize(10)));
    }

    @Test
    void answersCanBeRated_questionsCannot() throws Exception {
        String session = createSession(null);
        List<Sse> events = stream(session, "rate me " + w);
        String question = events.getFirst().read("$.question.id", String.class);
        String answer = events.getLast().read("$.answer.id", String.class);

        mockMvc.perform(rate(session, answer, "{\"value\":\"LIKE\"}")).andExpect(status().isNoContent());
        mockMvc.perform(get("/api/v1/ai/chat/sessions/{id}/messages", session).with(as(user)))
                .andExpect(jsonPath("$.items[1].feedback").value("LIKE"));
        mockMvc.perform(rate(session, answer, "{\"value\":null}")).andExpect(status().isNoContent());

        mockMvc.perform(rate(session, question, "{\"value\":\"LIKE\"}"))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.code").value("CHAT_MESSAGE_NOT_FOUND"));
        mockMvc.perform(rate(session, answer, "{\"value\":\"LOVE\"}")).andExpect(status().isBadRequest());
    }

    @Test
    void messageHistory_isPagedBackwardsInTime() throws Exception {
        String session = createSession(null);
        stream(session, "older " + w);
        stream(session, "newer " + w);

        String page1 = mockMvc.perform(get("/api/v1/ai/chat/sessions/{id}/messages", session).param("limit", "2").with(as(user)))
                .andExpect(jsonPath("$.items[0].content").value("newer " + w))
                .andExpect(jsonPath("$.items[1].role").value("ASSISTANT"))
                .andReturn().getResponse().getContentAsString();

        mockMvc.perform(get("/api/v1/ai/chat/sessions/{id}/messages", session).param("limit", "2")
                        .param("cursor", JsonPath.<String>read(page1, "$.nextCursor")).with(as(user)))
                .andExpect(jsonPath("$.items[0].content").value("older " + w))
                .andExpect(jsonPath("$.nextCursor").value(nullValue()));
    }

    // ---------------------------------------------------------------- bin, import, regenerate, guest

    @Test
    void deletedConversations_goToTheBin_canBeRestored_andArePurgedAfter30Days() throws Exception {
        String kept = createSession("Bin " + w);
        mockMvc.perform(delete("/api/v1/ai/chat/sessions/{id}", kept).with(as(user))).andExpect(status().isNoContent());
        mockMvc.perform(get("/api/v1/ai/chat/sessions/{id}", kept).with(as(user))).andExpect(status().isNotFound());

        mockMvc.perform(put("/api/v1/ai/chat/sessions/{id}/restore", kept).with(as(user)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.id").value(kept));
        mockMvc.perform(get("/api/v1/ai/chat/sessions/{id}", kept).with(as(user))).andExpect(status().isOk());
        // Not in the bin (any more): nothing to restore. Someone else's: invisible.
        mockMvc.perform(put("/api/v1/ai/chat/sessions/{id}/restore", kept).with(as(user))).andExpect(status().isNotFound());

        String old = createSession("Old " + w);
        mockMvc.perform(delete("/api/v1/ai/chat/sessions/{id}", old).with(as(user))).andExpect(status().isNoContent());
        jdbc.sql("UPDATE chat_sessions SET deleted_at = now() - interval '31 days' WHERE id = :id")
                .param("id", UUID.fromString(old)).update();
        mockMvc.perform(put("/api/v1/ai/chat/sessions/{id}/restore", old).with(as(UUID.randomUUID()))).andExpect(status().isNotFound());

        assertThat(binPurger.purge()).isGreaterThanOrEqualTo(1);
        assertThat(jdbc.sql("SELECT count(*) FROM chat_sessions WHERE id = :id").param("id", UUID.fromString(old))
                .query(Long.class).single()).isZero();
    }

    @Test
    void aGuestConversation_isImportedInOrder_withoutUsingTheQuota() throws Exception {
        String body = """
                {"messages":[{"role":"USER","content":"What is asked at Initech %1$s?"},
                             {"role":"ASSISTANT","content":"Mostly DSA."},
                             {"role":"USER","content":"And the HR round?"}]}
                """.formatted(w);
        String id = JsonPath.read(mockMvc.perform(post("/api/v1/ai/chat/sessions/import").with(as(user))
                        .contentType(MediaType.APPLICATION_JSON).content(body))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.title").value(ChatTitles.fromFirstMessage("What is asked at Initech " + w + "?")))
                .andReturn().getResponse().getContentAsString(), "$.id");

        mockMvc.perform(get("/api/v1/ai/chat/sessions/{id}/messages", id).with(as(user)))
                .andExpect(jsonPath("$.items[*].role").value(org.hamcrest.Matchers.contains("USER", "ASSISTANT", "USER")))
                .andExpect(jsonPath("$.items[1].content").value("Mostly DSA."));
        mockMvc.perform(get("/api/v1/ai/chat/quota").with(as(user))).andExpect(jsonPath("$.used").value(0));
        mockMvc.perform(post("/api/v1/ai/chat/sessions/import").with(as(user))
                        .contentType(MediaType.APPLICATION_JSON).content("{\"messages\":[]}"))
                .andExpect(status().isBadRequest());
    }

    @Test
    void regenerate_replacesOnlyTheLatestAnswer() throws Exception {
        String session = createSession(null);
        String firstAnswer = done(stream(session, "Tell me about the rounds " + w)).read("$.answer.id", String.class);
        String latest = done(stream(session, "And the HR round " + w)).read("$.answer.id", String.class);

        mockMvc.perform(post("/api/v1/ai/chat/sessions/{s}/messages/{m}/regenerate", session, firstAnswer).with(as(user)))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("CHAT_ANSWER_NOT_REGENERATABLE"));

        String regenerated = done(streamOf(post("/api/v1/ai/chat/sessions/{s}/messages/{m}/regenerate", session, latest)
                .with(as(user)))).read("$.answer.id", String.class);

        List<String> ids = jdbc.sql("SELECT id::text FROM chat_messages WHERE session_id = :s ORDER BY seq")
                .param("s", UUID.fromString(session)).query(String.class).list();
        assertThat(ids).hasSize(4).contains(firstAnswer).doesNotContain(latest).endsWith(regenerated);
    }

    @Test
    void aGuest_canAskWithoutAnAccount_nothingIsStored_andTheQuotaCountsPerAddress() throws Exception {
        String address = "10." + (int) (Math.random() * 250) + "." + (int) (Math.random() * 250) + "." + (int) (Math.random() * 250);
        long sessionsBefore = jdbc.sql("SELECT count(*) FROM chat_sessions").query(Long.class).single();
        String question = """
                {"content":"How are interviews at Initech %s?",
                 "history":[{"role":"USER","content":"hi"},{"role":"ASSISTANT","content":"Hello!"}]}
                """.formatted(w);

        List<Sse> events = streamOf(guest(address, question));
        assertThat(events.getFirst().event()).isEqualTo("start");
        assertThat(done(events).read("$.content", String.class)).isNotBlank();
        assertThat(jdbc.sql("SELECT count(*) FROM chat_sessions").query(Long.class).single()).isEqualTo(sessionsBefore);

        // Daily guest limit (3 by default): the 4th question from this address is refused...
        streamOf(guest(address, question));
        streamOf(guest(address, question));
        mockMvc.perform(guest(address, question))
                .andExpect(status().isTooManyRequests())
                .andExpect(jsonPath("$.code").value("DAILY_AI_QUOTA_EXCEEDED"));
        // ...while another address may still ask
        assertThat(done(streamOf(guest(address + "9", question))).read("$.content", String.class)).isNotBlank();
    }

    private MockHttpServletRequestBuilder guest(String address, String body) {
        return post("/api/v1/ai/chat/guest").contentType(MediaType.APPLICATION_JSON).content(body)
                .with(request -> {
                    request.setRemoteAddr(address);
                    return request;
                });
    }

    private List<Sse> streamOf(MockHttpServletRequestBuilder request) throws Exception {
        MvcResult result = mockMvc.perform(request.accept(MediaType.TEXT_EVENT_STREAM))
                .andExpect(request().asyncStarted())
                .andReturn();
        result.getAsyncResult(20_000);
        return Sse.parse(result.getResponse().getContentAsString(StandardCharsets.UTF_8));
    }

    private static Sse done(List<Sse> events) {
        return events.stream().filter(event -> event.event().equals("done")).findFirst()
                .orElseThrow(() -> new AssertionError("No done event in " + events));
    }

    // ---------------------------------------------------------------- helpers

    private String createSession(String title) throws Exception {
        String body = title == null ? "{}" : "{\"title\":\"" + title + "\"}";
        String response = mockMvc.perform(post("/api/v1/ai/chat/sessions").with(as(user))
                        .contentType(MediaType.APPLICATION_JSON).content(body))
                .andExpect(status().isCreated())
                .andExpect(header().string(HttpHeaders.LOCATION, containsString("/api/v1/ai/chat/sessions/")))
                .andReturn().getResponse().getContentAsString();
        return JsonPath.read(response, "$.id");
    }

    private MockHttpServletRequestBuilder ask(String session, String content) {
        return ask(user, session, content);
    }

    private static MockHttpServletRequestBuilder ask(UUID who, String session, String content) {
        return post("/api/v1/ai/chat/sessions/{id}/messages", session).with(as(who))
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"content\":" + json(content) + "}");
    }

    private MockHttpServletRequestBuilder rate(String session, String message, String body) {
        return put("/api/v1/ai/chat/sessions/{id}/messages/{m}/feedback", session, message).with(as(user))
                .contentType(MediaType.APPLICATION_JSON).content(body);
    }

    /** Sends a question and waits until the SSE stream is complete. */
    private List<Sse> stream(String session, String content) throws Exception {
        MvcResult result = mockMvc.perform(ask(session, content).accept(MediaType.TEXT_EVENT_STREAM))
                .andExpect(request().asyncStarted())
                .andReturn();
        result.getAsyncResult(20_000);
        return Sse.parse(result.getResponse().getContentAsString(StandardCharsets.UTF_8));
    }

    private void index(ProducerRecord<String, String> event) {
        kafkaTemplate.send(event).join();
        UUID postId = UUID.fromString(event.key());
        Await.until(() -> postVectors.vectorOf(postId).isPresent());
    }

    private String summaryOf(UUID sessionId) {
        return jdbc.sql("SELECT summary FROM chat_sessions WHERE id = :id").param("id", sessionId)
                .query(String.class).optional().orElse(null);
    }

    private static String json(String text) {
        return "\"" + text.replace("\\", "\\\\").replace("\"", "\\\"") + "\"";
    }

    private static RequestPostProcessor as(UUID user) {
        return jwt().jwt(token -> token.subject(user.toString()).claim("roles", List.of("USER")));
    }

    /** One Server-Sent Event: "event:delta\ndata:{...}\n\n". */
    record Sse(String event, String data) {

        <T> T read(String path, Class<T> type) {
            return JsonPath.parse(data).read(path, type);
        }

        static List<Sse> parse(String body) {
            List<Sse> events = new ArrayList<>();
            for (String block : body.split("\n\n")) {
                String event = null;
                StringBuilder data = new StringBuilder();
                for (String line : block.split("\n")) {
                    if (line.startsWith("event:")) {
                        event = line.substring("event:".length()).strip();
                    } else if (line.startsWith("data:")) {
                        data.append(line.substring("data:".length()));
                    }
                }
                if (event != null) {
                    events.add(new Sse(event, data.toString()));
                }
            }
            return events;
        }
    }
}
