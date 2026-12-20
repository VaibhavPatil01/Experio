package com.experio.notification.notifications;

public enum NotificationType {
    /** Someone commented on your post. */
    POST_COMMENTED,
    /** Someone replied to your comment (or in your comment's thread). */
    COMMENT_REPLIED,
    /** A newly published post matches your profile (computed by ai-service). */
    POST_MATCHED
}
