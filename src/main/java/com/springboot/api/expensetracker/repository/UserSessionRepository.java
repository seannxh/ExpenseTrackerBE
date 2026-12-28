package com.springboot.api.expensetracker.repository;

import com.springboot.api.expensetracker.model.UserSession;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;
import java.util.Optional;

public interface UserSessionRepository extends JpaRepository<UserSession, Long> {
    Optional<UserSession> findByTokenHash(String tokenHash);

    @Transactional
    @Modifying
    @Query("delete from UserSession s where s.userId = :userId")
    int deleteAllForUser(Long userId);

    @Transactional
    @Modifying
    @Query("delete from UserSession s where s.refreshTokenId = :refreshTokenId")
    int deleteByRefreshTokenId(Long refreshTokenId);

    @Transactional
    @Modifying
    @Query("delete from UserSession s where s.expiresAt < :now")
    int deleteExpired(Instant now);
}
