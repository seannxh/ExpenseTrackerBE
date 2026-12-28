package com.springboot.api.expensetracker.social;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.List;
import java.util.Optional;

public interface FriendRequestRepository extends JpaRepository<FriendRequest, Long> {

    Optional<FriendRequest> findBySenderIdAndRecipientId(Long senderId, Long recipientId);

    List<FriendRequest> findByRecipientIdOrderByCreatedAtDesc(Long recipientId);

    List<FriendRequest> findBySenderIdOrderByCreatedAtDesc(Long senderId);

    long countBySenderId(Long senderId);

    @Modifying(flushAutomatically = true)
    @Query("delete from FriendRequest r where (r.senderId = :a and r.recipientId = :b) or (r.senderId = :b and r.recipientId = :a)")
    void deleteBetween(@Param("a") Long a, @Param("b") Long b);
}
