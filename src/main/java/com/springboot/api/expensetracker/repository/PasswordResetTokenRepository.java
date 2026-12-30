package com.springboot.api.expensetracker.repository;

import com.springboot.api.expensetracker.model.PasswordResetToken;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;
import java.util.Optional;

public interface PasswordResetTokenRepository extends JpaRepository<PasswordResetToken, Long> {
    Optional<PasswordResetToken> findByTokenHash(String tokenHash);

    long countByUserIdAndCreatedAtAfter(Long userId, Instant since);

    /** Marks a token used if it still works. Returns 1 when it did, 0 when it was used, expired or never existed. */
    @Transactional
    @Modifying
    @Query("update PasswordResetToken t set t.used = true where t.tokenHash = :hash and t.used = false and t.expiresAt > :now")
    int use(String hash, Instant now);

    @Transactional
    @Modifying
    @Query("update PasswordResetToken t set t.used = true where t.userId = :userId and t.used = false")
    int invalidateAllForUser(Long userId);

    @Transactional
    @Modifying
    @Query("delete from PasswordResetToken t where t.expiresAt < :now")
    int deleteExpired(Instant now);

    @Transactional
    void deleteByUserId(Long userId);
}
