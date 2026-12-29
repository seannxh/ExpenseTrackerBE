package com.springboot.api.expensetracker.community;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.time.Instant;
import java.util.Collection;
import java.util.List;

public interface DealCommentRepository extends JpaRepository<DealComment, Long> {

    @Query("select c from DealComment c where c.postId = :postId and (c.status = :visible or c.authorId = :viewerId) "
            + "and c.authorId not in :hiddenAuthors order by c.createdAt asc, c.id asc")
    List<DealComment> findThread(@Param("postId") Long postId, @Param("visible") DealStatus visible,
                                 @Param("viewerId") Long viewerId, @Param("hiddenAuthors") Collection<Long> hiddenAuthors);

    long countByAuthorIdAndCreatedAtAfter(Long authorId, Instant after);

    List<DealComment> findByAuthorId(Long authorId);

    List<DealComment> findByParentId(Long parentId);

    List<DealComment> findByStatusInOrderByCreatedAtDesc(Collection<DealStatus> statuses);

    @Query("select c.id from DealComment c where c.postId in :postIds")
    List<Long> findIdsByPostIdIn(@Param("postIds") Collection<Long> postIds);

    @Modifying
    @Query("delete from DealComment c where c.postId in :postIds")
    void deleteByPostIdIn(@Param("postIds") Collection<Long> postIds);

    /** A person's newest visible comments, for their profile. */
    List<DealComment> findTop20ByAuthorIdAndStatusOrderByCreatedAtDescIdDesc(Long authorId, DealStatus status);
}
