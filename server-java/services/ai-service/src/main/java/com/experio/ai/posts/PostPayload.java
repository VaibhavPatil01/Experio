package com.experio.ai.posts;

/** Payload keys of a point in the posts collection: written by {@link PostIndex}, read by searches. */
public final class PostPayload {

    public static final String POST_ID = "postId";
    public static final String AUTHOR_ID = "authorId";
    public static final String ANONYMOUS = "anonymous";
    public static final String TITLE = "title";
    public static final String COMPANY = "company";
    public static final String ROLE = "role";
    public static final String POST_TYPE = "postType";
    public static final String INTERVIEW_RESULT = "interviewResult";
    public static final String TECHNOLOGIES = "technologies";
    public static final String CREATED_AT = "createdAt";

    private PostPayload() {
    }
}
