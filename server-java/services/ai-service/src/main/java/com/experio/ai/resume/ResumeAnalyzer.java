package com.experio.ai.resume;

import com.experio.ai.chat.Citation;
import com.experio.ai.search.PostSearchService;
import com.experio.ai.search.RetrievedPost;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.ai.chat.messages.SystemMessage;
import org.springframework.ai.chat.messages.UserMessage;
import org.springframework.ai.chat.metadata.Usage;
import org.springframework.ai.chat.model.ChatModel;
import org.springframework.ai.chat.model.ChatResponse;
import org.springframework.ai.chat.prompt.ChatOptions;
import org.springframework.ai.chat.prompt.Prompt;
import org.springframework.ai.converter.BeanOutputConverter;
import org.springframework.ai.google.genai.GoogleGenAiChatOptions;
import org.springframework.stereotype.Component;

import java.util.ArrayList;
import java.util.List;

/**
 * Runs one analysis: retrieve interview experiences for the target, ask Gemini for a structured
 * report, check it. Called by the worker, never inside a request (it takes 10 - 60 s).
 * <p>
 * <b>Structured output:</b> {@link BeanOutputConverter} derives a JSON schema from {@link ResumeReport},
 * and Gemini is told to answer as JSON in that schema ({@code responseMimeType} + {@code responseSchema}).
 * The model is then constrained to that shape while generating, instead of being asked nicely to
 * produce JSON and hoping.
 */
@Component
class ResumeAnalyzer {

    private static final Logger log = LoggerFactory.getLogger(ResumeAnalyzer.class);

    private final PostSearchService search;
    private final ChatModel chatModel;
    private final ResumeProperties properties;
    private final BeanOutputConverter<ResumeReport> converter = new BeanOutputConverter<>(ResumeReport.class);

    ResumeAnalyzer(PostSearchService search, ChatModel chatModel, ResumeProperties properties) {
        this.search = search;
        this.chatModel = chatModel;
        this.properties = properties;
    }

    record Result(ResumeReport report, List<Citation> citedPosts, String model, Integer promptTokens,
                  Integer completionTokens) {
    }

    /**
     * @throws ResumeReport.InvalidReportException when the model's answer is not a usable report
     * @throws RuntimeException                    when the model call fails
     */
    Result analyze(ResumeAnalysis job) {
        List<RetrievedPost> sources = ResumePromptBuilder.withinBudget(sourcesFor(job), properties.sourcesMaxChars());
        Prompt prompt = new Prompt(List.of(
                new SystemMessage(ResumePromptBuilder.INSTRUCTIONS),
                new UserMessage(ResumePromptBuilder.userMessage(job.resumeText(), job.targetRole(),
                        job.targetCompany(), job.jobDescription(), sources))),
                jsonOptions());

        ChatResponse response = chatModel.call(prompt);
        String json = response.getResult() == null ? null : response.getResult().getOutput().getText();
        if (json == null || json.isBlank()) {
            throw new ResumeReport.InvalidReportException("The model returned no text");
        }
        ResumeReport report;
        try {
            report = converter.convert(json);
        } catch (RuntimeException e) {
            throw new ResumeReport.InvalidReportException("The model did not return valid report JSON", e);
        }
        ResumeReport clean = report.sanitized(sources.size(), job.resumeText());

        List<Citation> cited = new ArrayList<>();
        for (int n : clean.citedSources()) {
            RetrievedPost post = sources.get(n - 1);
            cited.add(new Citation(n, post.postId(), post.title(), post.company(), post.role(), post.similarity()));
        }
        Usage usage = response.getMetadata().getUsage();
        return new Result(clean, cited, response.getMetadata().getModel(),
                usage == null ? null : usage.getPromptTokens(), usage == null ? null : usage.getCompletionTokens());
    }

    /** Graceful degradation: without platform data the report is still useful, just less specific. */
    private List<RetrievedPost> sourcesFor(ResumeAnalysis job) {
        try {
            return search.retrieve(ResumePromptBuilder.retrievalQuery(job.targetRole(), job.targetCompany(), job.jobDescription()),
                    properties.sources(), properties.sourceMinSimilarity());
        } catch (RuntimeException e) {
            log.warn("Retrieval failed for analysis {}, continuing without sources: {}", job.id(), e.getMessage());
            return List.of();
        }
    }

    /**
     * JSON mode with our schema. Options sent with a prompt REPLACE the model's defaults in Spring AI
     * 2.0 (they are not merged), so they start as a copy of the defaults (model, max tokens...) and
     * only change what this call needs.
     */
    private ChatOptions jsonOptions() {
        GoogleGenAiChatOptions.Builder options = chatModel.getOptions() instanceof GoogleGenAiChatOptions defaults
                ? defaults.mutate()
                : GoogleGenAiChatOptions.builder(); // a test double: the options are ignored anyway
        return options
                .responseMimeType("application/json")
                .responseSchema(converter.getJsonSchema())
                // A review should be consistent, not creative
                .temperature(0.2)
                .build();
    }
}
