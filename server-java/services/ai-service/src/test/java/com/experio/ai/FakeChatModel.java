package com.experio.ai;

import org.springframework.ai.chat.messages.AssistantMessage;
import org.springframework.ai.chat.messages.Message;
import org.springframework.ai.chat.messages.MessageType;
import org.springframework.ai.chat.metadata.ChatResponseMetadata;
import org.springframework.ai.chat.metadata.DefaultUsage;
import org.springframework.ai.chat.model.ChatModel;
import org.springframework.ai.chat.model.ChatResponse;
import org.springframework.ai.chat.model.Generation;
import org.springframework.ai.chat.prompt.Prompt;
import reactor.core.publisher.Flux;

import java.time.Duration;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.atomic.AtomicInteger;

/**
 * Stands in for Gemini chat in tests: no network, no key, no cost, deterministic.
 * <p>
 * Behaviour is chosen by words in the question, so tests running one after another never interfere:
 * <ul>
 *   <li>default: a short answer in three pieces. With sources in the prompt it cites [Source 1] and a
 *       made-up [Source 99] (to prove invented citations are dropped).</li>
 *   <li>{@link #FAIL_AT_ONCE}, {@link #FAIL_MIDWAY}, {@link #HANG}, {@link #ENDLESS}: failure modes.</li>
 *   <li>Resume reports: {@link #RESUME_FAILS}, {@link #RESUME_FLAKY}, {@link #RESUME_HANGS},
 *       {@link #RESUME_GARBAGE} anywhere in the prompt (tests put them in the target role).</li>
 * </ul>
 * Every prompt is recorded, so tests can check what the model was given.
 */
public class FakeChatModel implements ChatModel {

    public static final String MODEL = "fake-chat-model";

    /** The model fails before producing anything (e.g. 503 from Gemini). */
    public static final String FAIL_AT_ONCE = "chatoutage";
    /** The model produces two pieces, then fails. */
    public static final String FAIL_MIDWAY = "chatbreaks";
    /** The model never answers (a hanging connection). */
    public static final String HANG = "chathangs";
    /** The model keeps producing pieces for a long time (to test a reader who leaves). */
    public static final String ENDLESS = "chatendless";

    /** Resume analysis: the model call fails every time. */
    public static final String RESUME_FAILS = "resumeoutage";
    /** Resume analysis: the first call fails (rate limit), the next one works. */
    public static final String RESUME_FLAKY = "resumeflaky";
    /** Resume analysis: the call never returns (until interrupted). */
    public static final String RESUME_HANGS = "resumehangs";
    /** Resume analysis: the answer is not JSON at all. */
    public static final String RESUME_GARBAGE = "resumegarbage";

    private final List<Prompt> streamed = new CopyOnWriteArrayList<>();
    private final List<Prompt> called = new CopyOnWriteArrayList<>();
    private final AtomicInteger cancellations = new AtomicInteger();
    private final AtomicInteger interruptedCalls = new AtomicInteger();
    private final Map<String, AtomicInteger> attempts = new ConcurrentHashMap<>();

    @Override
    public Flux<ChatResponse> stream(Prompt prompt) {
        streamed.add(prompt);
        String question = lastUserText(prompt);
        if (question.contains(FAIL_AT_ONCE)) {
            return Flux.error(new IllegalStateException("Simulated Gemini failure: 503 Service Unavailable"));
        }
        if (question.contains(FAIL_MIDWAY)) {
            return Flux.just(piece("Partial "), piece("answer "))
                    .concatWith(Flux.error(new IllegalStateException("Simulated Gemini failure mid-answer")));
        }
        if (question.contains(HANG)) {
            return Flux.never();
        }
        if (question.contains(ENDLESS)) {
            return Flux.interval(Duration.ofMillis(10))
                    .take(3000)
                    .map(i -> piece("word" + i + " "))
                    .doOnCancel(cancellations::incrementAndGet);
        }
        boolean hasSources = question.contains("<source id=\"1\">");
        List<String> pieces = hasSources
                ? List.of("From Experio experiences: ", "practise graphs [Source 1]. ", "Also see [Source 99].")
                : List.of("General ", "advice ", "without sources.");
        return Flux.fromIterable(pieces).map(this::piece)
                .concatWith(Flux.just(last()));
    }

    /** Non-streaming calls: conversation summaries, and resume reports (the prompt has a {@code <resume>}). */
    @Override
    public ChatResponse call(Prompt prompt) {
        called.add(prompt);
        String text = lastUserText(prompt);
        if (text.contains("<resume>")) {
            return resumeReport(text);
        }
        return response("Summary #" + called.size() + ": the user prepares for interviews.", null);
    }

    /**
     * The default report breaks every rule the analyzer must enforce: a score of 150 and one of -5, a
     * made-up source number (42), a PLATFORM claim without a real source, an empty strength, and a
     * rewrite of a sentence that is not in the resume. It also has a field the schema does not know.
     */
    private ChatResponse resumeReport(String text) {
        if (text.contains(RESUME_FAILS)) {
            throw new IllegalStateException("Simulated Gemini failure: 503 Service Unavailable");
        }
        if (text.contains(RESUME_FLAKY) && attempts.computeIfAbsent(text, k -> new AtomicInteger()).incrementAndGet() == 1) {
            throw new IllegalStateException("Simulated Gemini failure: 429 Too Many Requests");
        }
        if (text.contains(RESUME_HANGS)) {
            try {
                Thread.sleep(Duration.ofSeconds(30));
            } catch (InterruptedException e) {
                interruptedCalls.incrementAndGet(); // the worker gave up and interrupted the call
                Thread.currentThread().interrupt();
                throw new IllegalStateException("Interrupted", e);
            }
        }
        if (text.contains(RESUME_GARBAGE)) {
            return response("I am sorry, I can only answer in prose.", new DefaultUsage(900, 12));
        }
        return response("""
                {"summary":"A solid backend resume; add measurable impact to every project.",
                 "scores":{"overall":150,"roleFit":72,"technicalSkills":-5,"impact":55,"atsReadiness":90},
                 "strengths":["Java and Spring Boot backend work","  "],
                 "skillGaps":[{"skill":"Kafka","level":"MISSING","note":"Asked in most backend rounds"}],
                 "recommendations":[
                   {"priority":"HIGH","title":"Show impact","problem":"No numbers in projects",
                    "suggestion":"Add latency or scale figures you really measured","basis":"PLATFORM","sources":[1,42]},
                   {"priority":"LOW","title":"Practise system design","problem":"Not shown",
                    "suggestion":"Prepare one design story","basis":"PLATFORM","sources":[42]}],
                 "rewrites":[
                   {"original":"built a payments service in java","improved":"Built a Java payments service handling card refunds","reason":"Outcome first"},
                   {"original":"Led a team of 50 engineers","improved":"Led 50 engineers","reason":"Invented"}],
                 "atsIssues":["No Skills heading"],
                 "confidence":0.9}
                """, new DefaultUsage(1500, 400));
    }

    /** The prompts of streamed answers whose last user message contains {@code marker}. */
    public List<Prompt> streamedPromptsContaining(String marker) {
        return streamed.stream().filter(prompt -> lastUserText(prompt).contains(marker)).toList();
    }

    /** The resume report prompts that contain {@code marker}. */
    public List<Prompt> reportPromptsContaining(String marker) {
        return called.stream()
                .filter(prompt -> lastUserText(prompt).contains("<resume>") && lastUserText(prompt).contains(marker))
                .toList();
    }

    /** The summary prompts that contain {@code marker}. */
    public List<Prompt> summaryPromptsContaining(String marker) {
        return called.stream().filter(prompt -> lastUserText(prompt).contains(marker)).toList();
    }

    public int cancellations() {
        return cancellations.get();
    }

    /** Non-streaming calls (summaries, resume reports) that were interrupted while running. */
    public int interruptedCalls() {
        return interruptedCalls.get();
    }

    public static String lastUserText(Prompt prompt) {
        List<Message> messages = prompt.getInstructions();
        for (int i = messages.size() - 1; i >= 0; i--) {
            if (messages.get(i).getMessageType() == MessageType.USER) {
                return messages.get(i).getText();
            }
        }
        return "";
    }

    private ChatResponse piece(String text) {
        return response(text, null);
    }

    /** Gemini reports token usage with the last chunk. */
    private ChatResponse last() {
        return response("", new DefaultUsage(120, 30));
    }

    private static ChatResponse response(String text, DefaultUsage usage) {
        ChatResponseMetadata.Builder metadata = ChatResponseMetadata.builder().model(MODEL);
        if (usage != null) {
            metadata.usage(usage);
        }
        return new ChatResponse(List.of(new Generation(new AssistantMessage(text))), metadata.build());
    }
}
