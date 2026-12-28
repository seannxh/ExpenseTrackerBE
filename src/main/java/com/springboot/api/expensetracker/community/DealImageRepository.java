package com.springboot.api.expensetracker.community;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.Collection;
import java.util.Optional;

public interface DealImageRepository extends JpaRepository<DealImage, Long> {

    Optional<DealImage> findByPostId(Long postId);

    @Modifying
    @Query("delete from DealImage i where i.postId in :postIds")
    void deleteByPostIdIn(@Param("postIds") Collection<Long> postIds);
}
