package com.experio.core.post;

import com.experio.core.common.error.StaleVersionException;
import com.experio.core.common.security.CurrentUser;
import com.experio.core.company.Company;
import com.experio.core.company.CompanyService;
import com.experio.core.user.User;
import com.experio.core.user.UserNotFoundException;
import com.experio.core.user.UserService;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.UUID;

/**
 * Use cases for a single post. Every method returns a {@link PostResponse} built inside the
 * transaction, so lazy relations are never touched after the persistence context is closed.
 */
@Service
public class PostService {

    private final PostRepository postRepository;
    private final PostEngagementRepository engagementRepository;
    private final UserService userService;
    private final CompanyService companyService;
    private final ApplicationEventPublisher events;

    public PostService(PostRepository postRepository, PostEngagementRepository engagementRepository,
                       UserService userService, CompanyService companyService, ApplicationEventPublisher events) {
        this.postRepository = postRepository;
        this.engagementRepository = engagementRepository;
        this.userService = userService;
        this.companyService = companyService;
        this.events = events;
    }

    @Transactional
    public PostResponse create(CurrentUser actor, PostRequest request) {
        User author = userService.findById(actor.id()).orElseThrow(() -> new UserNotFoundException(actor.id()));
        Company company = companyService.findOrCreate(request.company());

        Post post = new Post(author, company, request.toDetails(), request.toRoundDetails());
        // Flush now so database-generated values (score, timestamps, version) are in the response
        Post saved = postRepository.saveAndFlush(post);
        // Written to the outbox in this same transaction: no post without its event, no event without its post
        events.publishEvent(new PostPublishedEvent(PostSnapshot.of(saved)));
        return PostResponse.from(saved, actor, ViewerState.NONE);
    }

    /** Public read; counts a view. {@code viewer} is null for anonymous visitors. */
    @Transactional
    public PostResponse view(UUID postId, CurrentUser viewer) {
        if (postRepository.incrementViewCount(postId) == 0) {
            throw new PostNotFoundException(postId);
        }
        Post post = postRepository.findWithDetailsById(postId).orElseThrow(() -> new PostNotFoundException(postId));
        return PostResponse.from(post, viewer, viewerStateOf(postId, viewer));
    }

    /**
     * Full replacement of the post's editable fields.
     *
     * @param expectedVersion the version the client last saw (from the If-Match header)
     */
    @Transactional
    public PostResponse update(UUID postId, CurrentUser actor, long expectedVersion, PostRequest request) {
        Post post = loadForChange(postId, actor);
        if (post.getVersion() != expectedVersion) {
            throw new StaleVersionException("Post " + postId + " is at version " + post.getVersion()
                    + ", client sent " + expectedVersion);
        }

        post.update(companyService.findOrCreate(request.company()), request.toDetails(), request.toRoundDetails());
        // Apply now: bumps @Version (and re-checks it in SQL), refreshes score and updatedAt for the response
        postRepository.flush();
        // After the flush, so the snapshot carries the new version: consumers use it to ignore stale copies
        events.publishEvent(new PostUpdatedEvent(PostSnapshot.of(post)));
        return PostResponse.from(post, actor, viewerStateOf(postId, actor));
    }

    @Transactional
    public void delete(UUID postId, CurrentUser actor) {
        postRepository.delete(loadForChange(postId, actor));
        events.publishEvent(new PostDeletedEvent(postId));
    }

    private ViewerState viewerStateOf(UUID postId, CurrentUser viewer) {
        return viewer == null ? ViewerState.NONE : engagementRepository.viewerState(postId, viewer.id());
    }

    /** Only the author or an admin may change a post. Ownership needs the row, so it is checked here. */
    private Post loadForChange(UUID postId, CurrentUser actor) {
        Post post = postRepository.findWithDetailsById(postId).orElseThrow(() -> new PostNotFoundException(postId));
        if (!post.isAuthoredBy(actor.id()) && !actor.admin()) {
            throw new PostAccessDeniedException(postId, actor.id());
        }
        return post;
    }
}
