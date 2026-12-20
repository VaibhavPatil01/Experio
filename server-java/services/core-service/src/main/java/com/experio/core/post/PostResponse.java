package com.experio.core.post;

import com.experio.core.common.security.CurrentUser;
import com.experio.core.company.Company;
import com.experio.core.user.User;

import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import java.util.UUID;

/**
 * A post as returned by the API. Author masking (anonymous / deleted) happens here and only here.
 */
public record PostResponse(
        UUID id,
        AuthorView author,
        CompanyView company,
        String role,
        PostType postType,
        String title,
        String content,
        String summary,
        String domain,
        HiringType hiringType,
        InterviewMode interviewMode,
        InterviewResult interviewResult,
        Difficulty difficulty,
        Short rating,
        LocalDate interviewDate,
        SalaryDto salary,
        List<String> technologies,
        List<String> dsaTopics,
        List<String> coreSubjects,
        List<String> tags,
        String preparationDuration,
        String preparationResources,
        String overallTips,
        boolean anonymous,
        int upvoteCount,
        int downvoteCount,
        int score,
        int commentCount,
        long viewCount,
        List<RoundResponse> rounds,
        boolean editable,
        Integer myVote,
        boolean bookmarked,
        Instant createdAt,
        Instant updatedAt,
        long version
) {

    static PostResponse from(Post post, CurrentUser viewer, ViewerState viewerState) {
        boolean viewerIsAuthor = viewer != null && post.isAuthoredBy(viewer.id());
        boolean editable = viewer != null && (viewerIsAuthor || viewer.admin());
        return new PostResponse(
                post.getId(),
                AuthorView.of(post, viewerIsAuthor),
                CompanyView.from(post.getCompany()),
                post.getRole(),
                post.getPostType(),
                post.getTitle(),
                post.getContent(),
                post.getSummary(),
                post.getDomain(),
                post.getHiringType(),
                post.getInterviewMode(),
                post.getInterviewResult(),
                post.getDifficulty(),
                post.getRating(),
                post.getInterviewDate(),
                SalaryDto.from(post.getSalary()),
                post.getTechnologies(),
                post.getDsaTopics(),
                post.getCoreSubjects(),
                post.getTags(),
                post.getPreparationDuration(),
                post.getPreparationResources(),
                post.getOverallTips(),
                post.isAnonymous(),
                post.getUpvoteCount(),
                post.getDownvoteCount(),
                post.getScore() == null ? 0 : post.getScore(),
                post.getCommentCount(),
                post.getViewCount(),
                post.getRounds().stream().map(RoundResponse::from).toList(),
                editable,
                viewerState.myVote(),
                viewerState.bookmarked(),
                post.getCreatedAt(),
                post.getUpdatedAt(),
                post.getVersion());
    }

    /**
     * Who wrote the post, as other people may see it.
     * id is null whenever the real author must not be revealed.
     */
    public record AuthorView(UUID id, String displayName, String avatarUrl) {

        static final String ANONYMOUS = "Anonymous";
        static final String DELETED = "Deleted user";

        static AuthorView of(Post post, boolean viewerIsAuthor) {
            User author = post.getAuthor();
            return author == null
                    ? of(null, null, null, post.isAnonymous(), viewerIsAuthor)
                    : of(author.getId(), author.getDisplayName(), author.getAvatarUrl(), post.isAnonymous(), viewerIsAuthor);
        }

        /** The single masking rule, shared by the post detail, the feed and comments. A hidden author has no picture either. */
        public static AuthorView of(UUID authorId, String displayName, String avatarUrl, boolean anonymousPost, boolean viewerIsAuthor) {
            if (authorId == null) {
                return new AuthorView(null, DELETED, null);
            }
            if (anonymousPost && !viewerIsAuthor) {
                return new AuthorView(null, ANONYMOUS, null);
            }
            return new AuthorView(authorId, displayName, avatarUrl);
        }
    }

    public record CompanyView(UUID id, String name, String slug) {

        static CompanyView from(Company company) {
            return new CompanyView(company.getId(), company.getName(), company.getSlug());
        }
    }

    public record RoundResponse(
            int position,
            RoundType roundType,
            String duration,
            Difficulty difficulty,
            List<String> topicsCovered,
            List<String> questionsAsked,
            String experienceAndTips,
            boolean mostImportant
    ) {

        static RoundResponse from(PostRound round) {
            return new RoundResponse(round.getPosition(), round.getRoundType(), round.getDuration(),
                    round.getDifficulty(), round.getTopicsCovered(), round.getQuestionsAsked(),
                    round.getExperienceAndTips(), round.isMostImportant());
        }
    }
}
