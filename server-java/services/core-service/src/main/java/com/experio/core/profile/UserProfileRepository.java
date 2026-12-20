package com.experio.core.profile;

import org.springframework.data.jpa.repository.EntityGraph;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.Optional;
import java.util.UUID;

interface UserProfileRepository extends JpaRepository<UserProfile, UUID> {

    /** Profile and its user in one SQL join (both are always needed to build a response). */
    @EntityGraph(attributePaths = "user")
    Optional<UserProfile> findWithUserByUserId(UUID userId);
}
