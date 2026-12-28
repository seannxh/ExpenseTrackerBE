package com.springboot.api.expensetracker.community;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.Collection;
import java.util.List;
import java.util.Optional;

public interface DealSaveRepository extends JpaRepository<DealSave, Long> {

    Optional<DealSave> findByPostIdAndUserId(Long postId, Long userId);

    @Query("select s.postId from DealSave s where s.userId = :userId and s.postId in :postIds")
    List<Long> findSavedAmong(@Param("userId") Long userId, @Param("postIds") Collection<Long> postIds);

    @Modifying
    @Query("delete from DealSave s where s.postId in :postIds")
    void deleteByPostIdIn(@Param("postIds") Collection<Long> postIds);

    @Modifying
    @Query("delete from DealSave s where s.userId = :userId")
    void deleteByUserId(@Param("userId") Long userId);
}
