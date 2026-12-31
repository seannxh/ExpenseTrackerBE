package com.springboot.api.expensetracker.social;

import org.springframework.data.domain.Limit;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;
import java.util.Optional;

public interface DirectMessageRepository extends JpaRepository<DirectMessage, Long> {

    /** Newest first; the service flips them so the app gets oldest first. */
    @Query("select m from DirectMessage m where m.conversationId = :conversationId and m.id < :before order by m.id desc")
    List<DirectMessage> findOlder(@Param("conversationId") Long conversationId, @Param("before") long before,
                                  Pageable page);

    /** For polling: only what arrived after the last message the app has. */
    @Query("select m from DirectMessage m where m.conversationId = :conversationId and m.id > :after order by m.id asc")
    List<DirectMessage> findNewer(@Param("conversationId") Long conversationId, @Param("after") long after,
                                  Pageable page);

    Optional<DirectMessage> findFirstByConversationIdOrderByIdDesc(Long conversationId);

    @Query("select coalesce(max(m.id), 0) from DirectMessage m where m.conversationId = :conversationId")
    long maxId(@Param("conversationId") Long conversationId);

    @Query("select count(m) from DirectMessage m where m.conversationId = :conversationId and m.senderId <> :userId and m.id > :after")
    long countUnreadIn(@Param("conversationId") Long conversationId, @Param("userId") Long userId,
                       @Param("after") long after);

    List<DirectMessage> findByIdGreaterThanAndSealedBodyIsNotNullOrderById(Long id, Limit limit);

    @Modifying
    @Transactional
    @Query("update DirectMessage m set m.sealedBody = :now where m.id = :id and m.sealedBody = :before")
    int reseal(@Param("id") Long id, @Param("before") String before, @Param("now") String now);
}
