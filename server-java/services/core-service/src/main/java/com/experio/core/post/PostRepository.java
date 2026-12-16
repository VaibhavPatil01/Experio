package com.experio.core.post;

import org.springframework.data.jpa.repository.EntityGraph;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.Optional;
import java.util.UUID;

public interface PostRepository extends JpaRepository<Post, UUID> {

    /**
     * Loads a post together with its company, author and rounds in one query (LEFT JOINs),
     * avoiding N+1 selects and LazyInitializationException outside the transaction.
     */
    @EntityGraph(attributePaths = {"company", "author", "rounds"})
    Optional<Post> findWithDetailsById(UUID id);
}
