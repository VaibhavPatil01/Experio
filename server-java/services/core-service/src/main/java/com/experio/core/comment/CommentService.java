package com.experio.core.comment;

import com.experio.core.comment.CommentExceptions.CommentForbiddenException;
import com.experio.core.comment.CommentExceptions.CommentNotFoundException;
import com.experio.core.comment.CommentExceptions.InvalidParentCommentException;
import com.experio.core.common.pagination.CursorPage;
import com.experio.core.common.security.CurrentUser;
import com.experio.core.post.Post;
import com.experio.core.post.PostNotFoundException;
import com.experio.core.post.PostRepository;
import com.experio.core.post.VoteResult;
import com.experio.core.user.User;
import com.experio.core.user.UserNotFoundException;
import com.experio.core.user.UserService;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Clock;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.stream.Collectors;

/**
 * Comments use cases. Writes go through the JPA entity (business rules live there);
 * reads use {@link CommentQueryRepository} projections so lists never trigger lazy loading.
 */
@Service
public class CommentService {

    static final int DEFAULT_PAGE_SIZE = 20;
    static final int REPLY_PREVIEW_SIZE = 3;

    private final CommentRepository commentRepository;
    private final CommentQueryRepository queryRepository;
    private final PostRepository postRepository;
    private final UserService userService;
    private final ApplicationEventPublisher events;
    private final Clock clock;

    public CommentService(CommentRepository commentRepository, CommentQueryRepository queryRepository,
                          PostRepository postRepository, UserService userService,
                          ApplicationEventPublisher events, Clock clock) {
        this.commentRepository = commentRepository;
        this.queryRepository = queryRepository;
        this.postRepository = postRepository;
        this.userService = userService;
        this.events = events;
        this.clock = clock;
    }

    // ---------------------------------------------------------------- writes

    /**
     * Adds a comment, or a reply when {@code parentId} is set. Answering a reply attaches the new
     * comment to the same thread (one level deep) and records whom it answers, like "@name".
     */
    @Transactional
    public CommentView create(UUID postId, CurrentUser actor, CommentRequest request) {
        Post post = postRepository.findById(postId).orElseThrow(() -> new PostNotFoundException(postId));
        User author = userService.findById(actor.id()).orElseThrow(() -> new UserNotFoundException(actor.id()));
        String content = request.content().trim();

        Comment comment;
        if (request.parentId() == null) {
            comment = Comment.onPost(post, author, content);
        } else {
            Comment target = commentRepository.findById(request.parentId())
                    .filter(candidate -> !candidate.isDeleted())
                    .orElseThrow(() -> new CommentNotFoundException(request.parentId()));
            if (!target.getPost().getId().equals(postId)) {
                throw new InvalidParentCommentException(request.parentId(), postId);
            }
            Comment threadRoot = target.isReply() ? target.getParent() : target;
            User answered = target.isReply() ? target.getAuthor() : null;
            comment = Comment.replyTo(threadRoot, author, answered, content);
        }

        commentRepository.saveAndFlush(comment);
        events.publishEvent(new CommentAddedEvent(
                comment.getId(),
                postId,
                author.getId(),
                post.getAuthor() == null ? null : post.getAuthor().getId(),
                comment.getParent() == null || comment.getParent().getAuthor() == null
                        ? null : comment.getParent().getAuthor().getId(),
                comment.getReplyToUser() == null ? null : comment.getReplyToUser().getId(),
                // Same rule as the comment list: the post author stays anonymous on their anonymous post
                post.isAnonymous() && post.isAuthoredBy(author.getId())));

        return view(comment.getId(), actor);
    }

    @Transactional
    public CommentView edit(UUID commentId, CurrentUser actor, CommentEditRequest request) {
        Comment comment = visibleComment(commentId);
        if (!comment.isAuthoredBy(actor.id())) {
            throw new CommentForbiddenException(commentId, actor.id());
        }
        comment.edit(request.content().trim(), clock.instant());
        commentRepository.flush();
        return view(commentId, actor);
    }

    /**
     * Soft delete, allowed for the comment's author, the post's author (moderating their own post)
     * and admins. Deleting an already deleted comment is a no-op (idempotent DELETE).
     */
    @Transactional
    public void delete(UUID commentId, CurrentUser actor) {
        Comment comment = commentRepository.findById(commentId).orElseThrow(() -> new CommentNotFoundException(commentId));
        if (comment.isDeleted()) {
            return;
        }
        boolean allowed = comment.isAuthoredBy(actor.id())
                || actor.admin()
                || comment.getPost().isAuthoredBy(actor.id());
        if (!allowed) {
            throw new CommentForbiddenException(commentId, actor.id());
        }
        comment.softDelete(clock.instant());
    }

    @Transactional
    public VoteResult vote(UUID commentId, CurrentUser actor, int value) {
        visibleComment(commentId);
        queryRepository.upsertVote(commentId, actor.id(), value);
        return voteResult(commentId, actor);
    }

    @Transactional
    public VoteResult removeVote(UUID commentId, CurrentUser actor) {
        visibleComment(commentId);
        queryRepository.deleteVote(commentId, actor.id());
        return voteResult(commentId, actor);
    }

    // ---------------------------------------------------------------- reads

    /** A page of top-level comments, each with its first replies. Two queries in total. */
    @Transactional(readOnly = true)
    public CursorPage<CommentView> list(UUID postId, CurrentUser viewer, Integer requestedLimit, String cursor) {
        PostContext post = queryRepository.postContext(postId).orElseThrow(() -> new PostNotFoundException(postId));
        int limit = requestedLimit == null ? DEFAULT_PAGE_SIZE : requestedLimit;
        UUID viewerId = viewer == null ? null : viewer.id();

        List<CommentRow> rows = queryRepository.topLevel(postId, viewerId, CommentCursor.decodeOrNull(cursor), limit + 1);
        boolean hasNext = rows.size() > limit;
        List<CommentRow> page = hasNext ? rows.subList(0, limit) : rows;

        Map<UUID, List<CommentView>> previews = queryRepository
                .replyPreviews(page.stream().map(CommentRow::id).toList(), viewerId, REPLY_PREVIEW_SIZE)
                .stream()
                .collect(Collectors.groupingBy(CommentRow::parentId, LinkedHashMap::new,
                        Collectors.mapping(reply -> CommentView.from(reply, post, viewer, List.of()), Collectors.toList())));

        List<CommentView> items = page.stream()
                .map(row -> CommentView.from(row, post, viewer, previews.getOrDefault(row.id(), List.of())))
                .toList();
        return new CursorPage<>(items, hasNext ? CommentCursor.after(page.getLast()).encode() : null);
    }

    /** Further replies of a thread ("show more replies"), oldest first. */
    @Transactional(readOnly = true)
    public CursorPage<CommentView> replies(UUID commentId, CurrentUser viewer, Integer requestedLimit, String cursor) {
        UUID viewerId = viewer == null ? null : viewer.id();
        CommentRow parent = queryRepository.findRow(commentId, viewerId)
                .orElseThrow(() -> new CommentNotFoundException(commentId));
        PostContext post = queryRepository.postContext(parent.postId())
                .orElseThrow(() -> new PostNotFoundException(parent.postId()));
        int limit = requestedLimit == null ? DEFAULT_PAGE_SIZE : requestedLimit;

        List<CommentRow> rows = queryRepository.replies(commentId, viewerId, CommentCursor.decodeOrNull(cursor), limit + 1);
        boolean hasNext = rows.size() > limit;
        List<CommentRow> page = hasNext ? rows.subList(0, limit) : rows;

        List<CommentView> items = page.stream().map(row -> CommentView.from(row, post, viewer, List.of())).toList();
        return new CursorPage<>(items, hasNext ? CommentCursor.after(page.getLast()).encode() : null);
    }

    // ---------------------------------------------------------------- helpers

    private Comment visibleComment(UUID commentId) {
        return commentRepository.findById(commentId)
                .filter(comment -> !comment.isDeleted())
                .orElseThrow(() -> new CommentNotFoundException(commentId));
    }

    private CommentView view(UUID commentId, CurrentUser viewer) {
        CommentRow row = queryRepository.findRow(commentId, viewer.id())
                .orElseThrow(() -> new CommentNotFoundException(commentId));
        PostContext post = queryRepository.postContext(row.postId())
                .orElseThrow(() -> new PostNotFoundException(row.postId()));
        return CommentView.from(row, post, viewer, List.of());
    }

    private VoteResult voteResult(UUID commentId, CurrentUser actor) {
        CommentRow row = queryRepository.findRow(commentId, actor.id())
                .orElseThrow(() -> new CommentNotFoundException(commentId));
        return new VoteResult(row.upvoteCount(), row.downvoteCount(), row.score(), row.myVote());
    }
}
