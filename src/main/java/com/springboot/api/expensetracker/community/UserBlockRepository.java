package com.springboot.api.expensetracker.community;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.List;
import java.util.Optional;

public interface UserBlockRepository extends JpaRepository<UserBlock, Long> {

    boolean existsByBlockerIdAndBlockedId(Long blockerId, Long blockedId);

    List<UserBlock> findByBlockerIdOrderByCreatedAtDesc(Long blockerId);

    Optional<UserBlock> findByIdAndBlockerId(Long id, Long blockerId);

    @Query("select b.blockedId from UserBlock b where b.blockerId = :blockerId")
    List<Long> findBlockedIds(@Param("blockerId") Long blockerId);

    @Modifying
    @Query("delete from UserBlock b where b.blockerId = :userId or b.blockedId = :userId")
    void deleteAllInvolving(@Param("userId") Long userId);
}
