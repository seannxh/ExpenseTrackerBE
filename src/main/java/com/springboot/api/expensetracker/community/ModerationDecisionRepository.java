package com.springboot.api.expensetracker.community;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.Collection;
import java.util.Optional;

public interface ModerationDecisionRepository extends JpaRepository<ModerationDecision, Long> {

    Optional<ModerationDecision> findFirstByTargetTypeAndTargetIdOrderByCreatedAtDescIdDesc(
            ModerationDecision.TargetType targetType, Long targetId);

    @Modifying
    @Query("delete from ModerationDecision d where d.targetType = :type and d.targetId in :ids")
    void deleteTargets(@Param("type") ModerationDecision.TargetType type, @Param("ids") Collection<Long> ids);
}
