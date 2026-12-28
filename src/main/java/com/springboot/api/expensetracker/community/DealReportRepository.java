package com.springboot.api.expensetracker.community;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.Collection;

public interface DealReportRepository extends JpaRepository<DealReport, Long> {

    boolean existsByPostIdAndReporterId(Long postId, Long reporterId);

    long countByPostId(Long postId);

    @Modifying
    @Query("delete from DealReport r where r.postId in :postIds")
    void deleteByPostIdIn(@Param("postIds") Collection<Long> postIds);

    @Modifying
    @Query("delete from DealReport r where r.reporterId = :reporterId")
    void deleteByReporterId(@Param("reporterId") Long reporterId);
}
