package com.experio.core.post;

import com.experio.core.common.security.CurrentUser;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.UUID;

/**
 * Votes and bookmarks. Every operation is idempotent (PUT/DELETE semantics): repeating a request,
 * e.g. after a network retry or a double click, leaves the same state as doing it once.
 */
@Service
public class PostEngagementService {

    private final PostEngagementRepository repository;

    public PostEngagementService(PostEngagementRepository repository) {
        this.repository = repository;
    }

    @Transactional
    public VoteResult vote(UUID postId, CurrentUser actor, int value) {
        repository.upsertVote(postId, actor.id(), value);
        return currentResult(postId, actor);
    }

    @Transactional
    public VoteResult removeVote(UUID postId, CurrentUser actor) {
        repository.deleteVote(postId, actor.id());
        return currentResult(postId, actor);
    }

    @Transactional
    public void bookmark(UUID postId, CurrentUser actor) {
        repository.addBookmark(postId, actor.id());
    }

    @Transactional
    public void removeBookmark(UUID postId, CurrentUser actor) {
        requireExisting(postId);
        repository.removeBookmark(postId, actor.id());
    }

    private VoteResult currentResult(UUID postId, CurrentUser actor) {
        return repository.voteResult(postId, actor.id()).orElseThrow(() -> new PostNotFoundException(postId));
    }

    private void requireExisting(UUID postId) {
        if (!repository.postExists(postId)) {
            throw new PostNotFoundException(postId);
        }
    }
}
