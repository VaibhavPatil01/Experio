package com.experio.core.comment;

import org.springframework.data.jpa.repository.JpaRepository;

import java.util.UUID;

/** Write side of comments (create, edit, soft delete). Listing is done by {@link CommentQueryRepository}. */
interface CommentRepository extends JpaRepository<Comment, UUID> {
}
