package com.experio.core.auth;

import com.experio.core.user.User;
import jakarta.persistence.LockModeType;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

interface UserTokenRepository extends JpaRepository<UserToken, UUID> {

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    Optional<UserToken> findByTokenHashAndPurpose(String tokenHash, TokenPurpose purpose);

    List<UserToken> findByUserAndPurposeAndUsedAtIsNull(User user, TokenPurpose purpose);
}
