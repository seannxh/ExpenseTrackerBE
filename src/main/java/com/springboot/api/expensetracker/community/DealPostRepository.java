package com.springboot.api.expensetracker.community;

import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.time.Instant;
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
            + "and p.authorId not in :hiddenAuthors "
            + "and (:videoOnly = false or p.videoUrl is not null)")
    Page<DealPost> findLive(@Param("status") DealStatus status, @Param("category") String category,
                            @Param("today") LocalDate today, @Param("hiddenAuthors") Collection<Long> hiddenAuthors,
                            @Param("videoOnly") boolean videoOnly, Pageable pageable);

    String LIVE = "p.status = :status and (:category is null or p.category = :category) "
            + "and (p.expiresOn is null or p.expiresOn >= :today) and p.authorId not in :hiddenAuthors "
            + "and (:videoOnly = false or p.videoUrl is not null)";

    /** New sort, keyset paging: posts older than the cursor (createdAt, id). Pass a Pageable for the limit only. */
    @Query("select p from DealPost p where " + LIVE + " and (:hasCursor = false or p.createdAt < :time "
            + "or (p.createdAt = :time and p.id < :id)) order by p.createdAt desc, p.id desc")
    List<DealPost> findLiveNewAfter(@Param("status") DealStatus status, @Param("category") String category,
                                    @Param("today") LocalDate today, @Param("hiddenAuthors") Collection<Long> hiddenAuthors,
                                    @Param("videoOnly") boolean videoOnly, @Param("hasCursor") boolean hasCursor,
                                    @Param("time") Instant time, @Param("id") Long id, Pageable limit);

    /** Top sort, keyset paging on (score, createdAt, id). Scores move, so the app drops any repeat it gets. */
    @Query("select p from DealPost p where " + LIVE + " and (:hasCursor = false or p.score < :score "
            + "or (p.score = :score and (p.createdAt < :time or (p.createdAt = :time and p.id < :id)))) "
            + "order by p.score desc, p.createdAt desc, p.id desc")
    List<DealPost> findLiveTopAfter(@Param("status") DealStatus status, @Param("category") String category,
                                    @Param("today") LocalDate today, @Param("hiddenAuthors") Collection<Long> hiddenAuthors,
                                    @Param("videoOnly") boolean videoOnly, @Param("hasCursor") boolean hasCursor,
                                    @Param("score") int score, @Param("time") Instant time, @Param("id") Long id,
                                    Pageable limit);

    /** Saved, keyset paging on the save's (createdAt, id). Each row is {post, savedAt, saveId}. */
    @Query("select p, s.createdAt, s.id from DealPost p, DealSave s where s.postId = p.id and s.userId = :userId "
            + "and (p.status = :status or p.authorId = :userId) and p.authorId not in :hiddenAuthors "
            + "and (:hasCursor = false or s.createdAt < :time or (s.createdAt = :time and s.id < :id)) "
            + "order by s.createdAt desc, s.id desc")
    List<Object[]> findSavedAfter(@Param("userId") Long userId, @Param("status") DealStatus status,
                                  @Param("hiddenAuthors") Collection<Long> hiddenAuthors,
                                  @Param("hasCursor") boolean hasCursor, @Param("time") Instant time,
                                  @Param("id") Long id, Pageable limit);

    /**
     * Live posts by people {@code userId} follows, minus anyone hidden from them. {@code hiddenAuthors} must not be
     * empty (pass a placeholder id).
     */
    @Query("select p from DealPost p where p.status = :status "
            + "and (p.expiresOn is null or p.expiresOn >= :today) "
            + "and p.authorId in (select f.followedId from Follow f where f.followerId = :userId) "
            + "and p.authorId not in :hiddenAuthors")
    Page<DealPost> findLiveFromFollowed(@Param("userId") Long userId, @Param("status") DealStatus status,
                                        @Param("today") LocalDate today,
                                        @Param("hiddenAuthors") Collection<Long> hiddenAuthors, Pageable pageable);

    long countByAuthorIdAndStatus(Long authorId, DealStatus status);

    /** Like {@link #findLiveFromFollowed}, keyset paging on (createdAt, id) after the cursor. */
    @Query("select p from DealPost p where p.status = :status "
            + "and (p.expiresOn is null or p.expiresOn >= :today) "
            + "and p.authorId in (select f.followedId from Follow f where f.followerId = :userId) "
            + "and p.authorId not in :hiddenAuthors "
            + "and (:hasCursor = false or p.createdAt < :time or (p.createdAt = :time and p.id < :id)) "
            + "order by p.createdAt desc, p.id desc")
    List<DealPost> findLiveFromFollowedAfter(@Param("userId") Long userId, @Param("status") DealStatus status,
                                             @Param("today") LocalDate today,
                                             @Param("hiddenAuthors") Collection<Long> hiddenAuthors,
                                             @Param("hasCursor") boolean hasCursor, @Param("time") Instant time,
                                             @Param("id") Long id, Pageable limit);

    /** Your saved deals, newest save first, that you can still see. */
    @Query(value = "select p from DealPost p, DealSave s where s.postId = p.id and s.userId = :userId "
            + "and (p.status = :status or p.authorId = :userId) and p.authorId not in :hiddenAuthors order by s.createdAt desc, s.id desc",
            countQuery = "select count(p) from DealPost p, DealSave s where s.postId = p.id and s.userId = :userId "
            + "and (p.status = :status or p.authorId = :userId) and p.authorId not in :hiddenAuthors")
    Page<DealPost> findSaved(@Param("userId") Long userId, @Param("status") DealStatus status,
                             @Param("hiddenAuthors") Collection<Long> hiddenAuthors, Pageable pageable);

    /** Atomic so two people voting at once can't lose an update. */
    @Modifying(flushAutomatically = true, clearAutomatically = true)
    @Query("update DealPost p set p.score = p.score + :delta where p.id = :id")
    int addToScore(@Param("id") Long id, @Param("delta") int delta);

    @Modifying(flushAutomatically = true, clearAutomatically = true)
    @Query("update DealPost p set p.commentCount = p.commentCount + :delta where p.id = :id")
    int addToCommentCount(@Param("id") Long id, @Param("delta") int delta);

    List<DealPost> findByStatusInOrderByCreatedAtDesc(Collection<DealStatus> statuses);

    @Query("select p.id from DealPost p where p.authorId = :authorId")
    List<Long> findIdsByAuthorId(@Param("authorId") Long authorId);

    @Modifying
    @Query("delete from DealPost p where p.authorId = :authorId")
    void deleteByAuthorId(@Param("authorId") Long authorId);

    /** A person's newest live posts, for their profile. */
    List<DealPost> findTop20ByAuthorIdAndStatusOrderByCreatedAtDescIdDesc(Long authorId, DealStatus status);
}
