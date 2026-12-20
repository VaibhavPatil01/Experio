package com.experio.core.post;

import org.springframework.data.jpa.repository.EntityGraph;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.Optional;
import java.util.UUID;

public interface PostRepository extends JpaRepository<Post, UUID> {

    /**
     * Loads a post together with its company, author and rounds in one query (LEFT JOINs),
     * avoiding N+1 selects and LazyInitializationException outside the transaction.
     */
    @EntityGraph(attributePaths = {"company", "author", "rounds"})
    Optional<Post> findWithDetailsById(UUID id);

    /**
     * Atomic increment done by the database ("read-modify-write" in one statement), so concurrent
     * views never lose counts. It bypasses the persistence context and does not bump @Version,
     * which is what we want: a view is not an edit and must not cause 412 conflicts for authors.
     *
     * @return number of updated rows (0 when the post does not exist)
     */
    @Modifying
    @Query(value = "UPDATE posts SET view_count = view_count + 1 WHERE id = :id", nativeQuery = true)
    int incrementViewCount(@Param("id") UUID id);
}
