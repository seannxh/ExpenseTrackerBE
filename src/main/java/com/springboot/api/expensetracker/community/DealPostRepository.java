package com.springboot.api.expensetracker.community;

import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.time.LocalDate;
import java.util.Collection;
import java.util.List;

public interface DealPostRepository extends JpaRepository<DealPost, Long> {

    /**
     * Live posts: visible and not past their end date. {@code category} null means every category.
     * {@code hiddenAuthors} are people the caller blocked; it must not be empty (pass a placeholder id).
     */
    @Query("select p from DealPost p where p.status = :status "
            + "and (:category is null or p.category = :category) "
            + "and (p.expiresOn is null or p.expiresOn >= :today) "
            + "and p.authorId not in :hiddenAuthors")
    Page<DealPost> findLive(@Param("status") DealStatus status, @Param("category") String category,
                            @Param("today") LocalDate today, @Param("hiddenAuthors") Collection<Long> hiddenAuthors,
                            Pageable pageable);

    /** Atomic so two people voting at once can't lose an update. */
    @Modifying(flushAutomatically = true, clearAutomatically = true)
    @Query("update DealPost p set p.score = p.score + :delta where p.id = :id")
    int addToScore(@Param("id") Long id, @Param("delta") int delta);

    @Query("select p.id from DealPost p where p.authorId = :authorId")
    List<Long> findIdsByAuthorId(@Param("authorId") Long authorId);

    @Modifying
    @Query("delete from DealPost p where p.authorId = :authorId")
    void deleteByAuthorId(@Param("authorId") Long authorId);
}
