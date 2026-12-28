package com.springboot.api.expensetracker.community;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.Collection;

public interface DealCommentReportRepository extends JpaRepository<DealCommentReport, Long> {

    boolean existsByCommentIdAndReporterId(Long commentId, Long reporterId);

    long countByCommentId(Long commentId);

    @Modifying
    @Query("delete from DealCommentReport r where r.commentId in :commentIds")
    void deleteByCommentIdIn(@Param("commentIds") Collection<Long> commentIds);

    @Modifying
    @Query("delete from DealCommentReport r where r.reporterId = :reporterId")
    void deleteByReporterId(@Param("reporterId") Long reporterId);
}
