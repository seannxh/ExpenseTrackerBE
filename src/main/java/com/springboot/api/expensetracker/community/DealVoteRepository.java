package com.springboot.api.expensetracker.community;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.Collection;
import java.util.List;
import java.util.Optional;

public interface DealVoteRepository extends JpaRepository<DealVote, Long> {

    Optional<DealVote> findByPostIdAndUserId(Long postId, Long userId);

    List<DealVote> findByUserIdAndPostIdIn(Long userId, Collection<Long> postIds);

    List<DealVote> findByUserId(Long userId);

    @Modifying
    @Query("delete from DealVote v where v.postId in :postIds")
    void deleteByPostIdIn(@Param("postIds") Collection<Long> postIds);

    @Modifying
    @Query("delete from DealVote v where v.userId = :userId")
    void deleteByUserId(@Param("userId") Long userId);
}
