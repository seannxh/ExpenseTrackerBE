package com.springboot.api.expensetracker.social;

import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.time.Instant;
import java.util.List;
import java.util.Optional;

/**
 * Read markers and the last-message time are changed with update queries, which always act on the newest row even
 * when the conversation was made in another transaction a moment ago.
 */
public interface ConversationRepository extends JpaRepository<Conversation, Long> {

    Optional<Conversation> findByLowUserIdAndHighUserId(Long lowUserId, Long highUserId);

    @Query("select c from Conversation c where (c.lowUserId = :userId or c.highUserId = :userId) "
            + "and c.lastMessageAt is not null order by c.lastMessageAt desc, c.id desc")
    List<Conversation> findRecentOf(@Param("userId") Long userId, Pageable page);

    @Modifying(flushAutomatically = true)
    @Query("update Conversation c set c.lastMessageAt = :at where c.id = :id")
    void touch(@Param("id") Long id, @Param("at") Instant at);

    @Modifying(flushAutomatically = true)
    @Query("update Conversation c set c.lowReadUpTo = :upTo where c.id = :id and c.lowUserId = :userId and c.lowReadUpTo < :upTo")
    int markLowRead(@Param("id") Long id, @Param("userId") Long userId, @Param("upTo") long upTo);

    @Modifying(flushAutomatically = true)
    @Query("update Conversation c set c.highReadUpTo = :upTo where c.id = :id and c.highUserId = :userId and c.highReadUpTo < :upTo")
    int markHighRead(@Param("id") Long id, @Param("userId") Long userId, @Param("upTo") long upTo);

    /** Messages sent to the user that they haven't seen, across every chat. */
    @Query("select count(m) from DirectMessage m join m.conversation c where m.senderId <> :userId and ("
            + "(c.lowUserId = :userId and m.id > c.lowReadUpTo) or (c.highUserId = :userId and m.id > c.highReadUpTo))")
    long countUnread(@Param("userId") Long userId);
}
