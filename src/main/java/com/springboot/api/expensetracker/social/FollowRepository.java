package com.springboot.api.expensetracker.social;

import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.Collection;
import java.util.List;

public interface FollowRepository extends JpaRepository<Follow, Long> {

    boolean existsByFollowerIdAndFollowedId(Long followerId, Long followedId);

    long countByFollowerId(Long followerId);

    /** Followers who aren't hidden from the viewer. {@code hidden} must not be empty (pass a placeholder id). */
    @Query("select count(f) from Follow f where f.followedId = :userId and f.followerId not in :hidden")
    long countFollowers(@Param("userId") Long userId, @Param("hidden") Collection<Long> hidden);

    @Query("select count(f) from Follow f where f.followerId = :userId and f.followedId not in :hidden")
    long countFollowing(@Param("userId") Long userId, @Param("hidden") Collection<Long> hidden);

    @Query("select f from Follow f where f.followedId = :userId and f.followerId not in :hidden order by f.createdAt desc, f.id desc")
    Page<Follow> followersOf(@Param("userId") Long userId, @Param("hidden") Collection<Long> hidden, Pageable page);

    @Query("select f from Follow f where f.followerId = :userId and f.followedId not in :hidden order by f.createdAt desc, f.id desc")
    Page<Follow> followingOf(@Param("userId") Long userId, @Param("hidden") Collection<Long> hidden, Pageable page);

    /** Which of these people {@code followerId} follows, in one query instead of one per person. */
    @Query("select f.followedId from Follow f where f.followerId = :followerId and f.followedId in :ids")
    List<Long> followedAmong(@Param("followerId") Long followerId, @Param("ids") Collection<Long> ids);

    @Modifying(flushAutomatically = true)
    @Query("delete from Follow f where f.followerId = :follower and f.followedId = :followed")
    int deletePair(@Param("follower") Long follower, @Param("followed") Long followed);

    @Modifying(flushAutomatically = true)
    @Query("delete from Follow f where (f.followerId = :a and f.followedId = :b) or (f.followerId = :b and f.followedId = :a)")
    void deleteBetween(@Param("a") Long a, @Param("b") Long b);
}
