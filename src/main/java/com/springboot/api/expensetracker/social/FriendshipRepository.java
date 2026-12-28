package com.springboot.api.expensetracker.social;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.List;

public interface FriendshipRepository extends JpaRepository<Friendship, Long> {

    boolean existsByLowUserIdAndHighUserId(Long lowUserId, Long highUserId);

    @Query("select f from Friendship f where f.lowUserId = :userId or f.highUserId = :userId order by f.createdAt desc")
    List<Friendship> findAllOf(@Param("userId") Long userId);

    @Modifying(flushAutomatically = true)
    @Query("delete from Friendship f where f.lowUserId = :low and f.highUserId = :high")
    int deletePair(@Param("low") Long low, @Param("high") Long high);
}
