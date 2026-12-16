package com.experio.core.post;

import java.time.LocalDate;
import java.util.List;

/**
 * Every author-editable field of a post, already validated and sanitized by the service layer.
 * Used for both creating and updating, so the two paths can never drift apart.
 */
public record PostDetails(
        String role,
        PostType postType,
        String title,
        String contentHtml,
        String contentText,
        String domain,
        HiringType hiringType,
        InterviewMode interviewMode,
        InterviewResult interviewResult,
        Difficulty difficulty,
        Short rating,
        LocalDate interviewDate,
        Salary salary,
        List<String> technologies,
        List<String> dsaTopics,
        List<String> coreSubjects,
        List<String> tags,
        String preparationDuration,
        String preparationResources,
        String overallTips,
        boolean anonymous
) {
}
