package com.springboot.api.expensetracker.social;

import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.time.Instant;
import java.util.Collection;
import java.util.List;
import java.util.Optional;

public interface UserProfileRepository extends JpaRepository<UserProfile, Long> {

    Optional<UserProfile> findByUserId(Long userId);

    Optional<UserProfile> findByUsername(String username);

    boolean existsByUsername(String username);

    List<UserProfile> findByUserIdIn(Collection<Long> userIds);

    /**
     * Usernames matching a LIKE {@code pattern} that uses ! as its escape character, shortest first. Build the
     * pattern with {@link ProfileService#prefixPattern}.
     */
    @Query("select p from UserProfile p where p.username like :pattern escape '!' and p.userId not in :excluded "
            + "order by length(p.username), p.username")
    List<UserProfile> search(@Param("pattern") String pattern, @Param("excluded") Collection<Long> excluded,
                             Pageable page);

    /**
     * Sets a new username straight in the database. An update always works on the latest row, even when this
     * transaction began before the profile was made (see {@link ProfileCreator}).
     */
    @Modifying(clearAutomatically = true, flushAutomatically = true)
    @Query("update UserProfile p set p.username = :username, p.usernameChangedAt = :at where p.userId = :userId")
    int updateUsername(@Param("userId") Long userId, @Param("username") String username, @Param("at") Instant at);
}
