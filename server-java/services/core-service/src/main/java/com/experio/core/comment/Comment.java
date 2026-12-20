package com.experio.core.comment;

import com.experio.core.post.Post;
import com.experio.core.user.User;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.FetchType;
import jakarta.persistence.Id;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.ManyToOne;
import jakarta.persistence.Table;
import org.hibernate.annotations.CreationTimestamp;
import org.hibernate.annotations.UpdateTimestamp;
import org.hibernate.annotations.UuidGenerator;

import java.time.Instant;
import java.util.UUID;

/**
 * A comment on a post, or a reply to a top-level comment (one level deep).
 * <p>
 * Structural columns (post, parent, author, reply target) are fixed after creation
 * ({@code updatable = false}): Hibernate never rewrites them, so an edit cannot move a comment, and
 * a database-side change such as author_id being set to NULL on account deletion is never overwritten.
 */
@Entity
@Table(name = "comments")
public class Comment {

    static final int MAX_LENGTH = 5000;

    @Id
    @UuidGenerator(style = UuidGenerator.Style.VERSION_7)
    private UUID id;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "post_id", updatable = false)
    private Post post;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "author_id", updatable = false)
    private User author;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "parent_id", updatable = false)
    private Comment parent;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "reply_to_user_id", updatable = false)
    private User replyToUser;

    private String content;

    // Maintained by database triggers (votes, replies); read-only here
    @Column(insertable = false, updatable = false)
    private int upvoteCount;

    @Column(insertable = false, updatable = false)
    private int downvoteCount;

    @Column(insertable = false, updatable = false)
    private int replyCount;

    private Instant editedAt;

    private Instant deletedAt;

    @CreationTimestamp
    private Instant createdAt;

    @UpdateTimestamp
    private Instant updatedAt;

    protected Comment() {
        // Required by JPA
    }

    private Comment(Post post, User author, Comment parent, User replyToUser, String content) {
        this.post = post;
        this.author = author;
        this.parent = parent;
        this.replyToUser = replyToUser;
        this.content = content;
    }

    static Comment onPost(Post post, User author, String content) {
        return new Comment(post, author, null, null, content);
    }

    /**
     * @param threadRoot  the top-level comment the reply is attached to
     * @param replyToUser who the reply answers when replying to another reply (shown as "@name"), or null
     */
    static Comment replyTo(Comment threadRoot, User author, User replyToUser, String content) {
        // getPost(), not the field: threadRoot may be a lazy Hibernate proxy (e.g. reply.getParent()),
        // and a proxy's own fields are never populated; only method calls load the real data.
        return new Comment(threadRoot.getPost(), author, threadRoot, replyToUser, content);
    }

    void edit(String newContent, Instant now) {
        this.content = newContent;
        this.editedAt = now;
    }

    /** Erases the text but keeps the row, so replies below a deleted comment keep their context. */
    void softDelete(Instant now) {
        if (deletedAt == null) {
            this.content = null;
            this.deletedAt = now;
        }
    }

    boolean isDeleted() {
        return deletedAt != null;
    }

    boolean isReply() {
        return parent != null;
    }

    boolean isAuthoredBy(UUID userId) {
        return author != null && userId != null && userId.equals(author.getId());
    }

    public UUID getId() {
        return id;
    }

    public Post getPost() {
        return post;
    }

    public User getAuthor() {
        return author;
    }

    public Comment getParent() {
        return parent;
    }

    public User getReplyToUser() {
        return replyToUser;
    }

    public String getContent() {
        return content;
    }

    public int getUpvoteCount() {
        return upvoteCount;
    }

    public int getDownvoteCount() {
        return downvoteCount;
    }

    public int getReplyCount() {
        return replyCount;
    }

    public Instant getEditedAt() {
        return editedAt;
    }

    public Instant getDeletedAt() {
        return deletedAt;
    }

    public Instant getCreatedAt() {
        return createdAt;
    }

    public Instant getUpdatedAt() {
        return updatedAt;
    }

    @Override
    public boolean equals(Object o) {
        if (this == o) return true;
        if (!(o instanceof Comment other)) return false;
        return id != null && id.equals(other.getId());
    }

    @Override
    public int hashCode() {
        return getClass().hashCode();
    }
}
