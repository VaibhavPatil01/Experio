package com.experio.core.post;

import com.experio.core.common.html.HtmlSanitizer;
import com.experio.core.common.html.HtmlSanitizer.SanitizedHtml;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.PastOrPresent;
import jakarta.validation.constraints.Size;

import java.time.LocalDate;
import java.util.List;

/** Body of POST /posts and PUT /posts/{id}. The version for updates travels in the If-Match header. */
public record PostRequest(
        @NotBlank @Size(max = 150) String company,
        @NotBlank @Size(max = 150) String role,
        @NotNull PostType postType,
        @NotBlank @Size(max = 200) String title,
        @Size(max = 100_000) String content,
        @Size(max = 100) String domain,
        HiringType hiringType,
        InterviewMode interviewMode,
        InterviewResult interviewResult,
        Difficulty difficulty,
        @Min(1) @Max(5) Short rating,
        @PastOrPresent LocalDate interviewDate,
        @Valid SalaryDto salary,
        @Size(max = 20) List<@NotBlank @Size(max = 50) String> technologies,
        @Size(max = 20) List<@NotBlank @Size(max = 50) String> dsaTopics,
        @Size(max = 20) List<@NotBlank @Size(max = 50) String> coreSubjects,
        @Size(max = 20) List<@NotBlank @Size(max = 50) String> tags,
        @Size(max = 50) String preparationDuration,
        @Size(max = 5_000) String preparationResources,
        @Size(max = 5_000) String overallTips,
        // Optional in JSON (defaults to false); a primitive would make Jackson 3 reject a missing value
        Boolean anonymous,
        @Size(max = 10) List<@NotNull @Valid RoundRequest> rounds
) {

    /** Sanitizes the rich-text content and converts the request into domain input. */
    PostDetails toDetails() {
        SanitizedHtml sanitized = HtmlSanitizer.sanitize(content);
        return new PostDetails(
                role.trim(), postType, title.trim(), sanitized.html(), sanitized.text(), domain,
                hiringType, interviewMode, interviewResult, difficulty, rating, interviewDate,
                salary == null ? null : salary.toSalary(),
                technologies, dsaTopics, coreSubjects, tags,
                preparationDuration, preparationResources, overallTips, Boolean.TRUE.equals(anonymous));
    }

    List<RoundDetails> toRoundDetails() {
        return rounds == null ? List.of() : rounds.stream().map(RoundRequest::toDetails).toList();
    }
}
