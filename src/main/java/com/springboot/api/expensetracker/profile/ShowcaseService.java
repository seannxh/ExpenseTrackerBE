package com.springboot.api.expensetracker.profile;

import com.springboot.api.expensetracker.community.*;
import com.springboot.api.expensetracker.exception.ApiException;
import com.springboot.api.expensetracker.model.Money;
import com.springboot.api.expensetracker.model.UserModel;
import com.springboot.api.expensetracker.repository.ExpenseRepository;
import com.springboot.api.expensetracker.repository.UserRepository;
import com.springboot.api.expensetracker.service.UserClock;
import com.springboot.api.expensetracker.social.FollowRepository;
import com.springboot.api.expensetracker.social.ProfileService;
import com.springboot.api.expensetracker.social.UserProfile;
import com.springboot.api.expensetracker.progress.ProgressResponse;
import com.springboot.api.expensetracker.progress.ProgressService;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.time.Clock;
import java.time.LocalDate;
import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;

/**
 * Profile pages. Accounts are private: only people who follow each other see a profile, and even then only the
 * parts its owner shares. Everything is checked here, so a hidden part never leaves the server.
 */
@Service
public class ShowcaseService {

    private final UserRepository users;
    private final ProfileService profiles;
    private final FollowRepository follows;
    private final UserBlockRepository blocks;
    private final AssetRepository assets;
    private final ExpenseRepository expenses;
    private final DealPostRepository posts;
    private final DealCommentRepository comments;
    private final ProgressService progress;
    private final Clock clock = Clock.systemDefaultZone();

    public ShowcaseService(UserRepository users, ProfileService profiles, FollowRepository follows,
                           UserBlockRepository blocks, AssetRepository assets, ExpenseRepository expenses,
                           DealPostRepository posts, DealCommentRepository comments, ProgressService progress) {
        this.progress = progress;
        this.users = users;
        this.profiles = profiles;
        this.follows = follows;
        this.blocks = blocks;
        this.assets = assets;
        this.expenses = expenses;
        this.posts = posts;
        this.comments = comments;
    }

    @Transactional(readOnly = true)
    public ShowcaseResponse showcase(String username, String email) {
        UserModel me = requireUser(email);
        UserProfile profile = profiles.requireByUsername(username);
        Long otherId = profile.getUserId();
        if (blocks.existsByBlockerIdAndBlockedId(me.getId(), otherId)
                || blocks.existsByBlockerIdAndBlockedId(otherId, me.getId())) {
            throw ApiException.notFound("User not found");
        }
        FollowStatus status = statusBetween(me.getId(), otherId);
        if (!status.canSeeProfile()) {
            return ShowcaseResponse.hidden(profile.getUsername(), status);
        }
        UserModel owner = status == FollowStatus.SELF ? me
                : users.findById(otherId).orElseThrow(() -> ApiException.notFound("User not found"));
        boolean self = status == FollowStatus.SELF;
        List<Asset> owned = assets.findByUserIdOrderByCreatedAtAscIdAsc(otherId);
        List<AssetResponse> shown = self ? owned.stream().map(AssetResponse::ownerView).toList()
                : owned.stream().filter(Asset::isShowOnProfile).map(AssetResponse::publicView).toList();
        boolean photos = self || owner.sharesPhotos();
        boolean spending = self || owner.sharesSpending();
        boolean level = self || owner.sharesLevel();
        ProgressResponse habits = spending || level ? progress.progressOf(owner) : null;
        java.util.Set<Long> noneHidden = java.util.Set.of(-1L);
        return new ShowcaseResponse(profile.getUsername(), status, true,
                photos ? owner.getAvatarUrl() : null,
                photos ? owner.getBackgroundUrl() : null,
                self || owner.sharesNetWorth() ? AssetService.summarize(owned, AssetResponse::publicView).netWorth() : null,
                shown,
                spending ? monthSpending(owner) : null,
                self || owner.sharesPosts() ? postsBy(otherId) : null,
                self || owner.sharesComments() ? commentsBy(otherId) : null,
                self ? PrivacySettings.of(owner) : null,
                follows.countFollowers(otherId, noneHidden), follows.countFollowing(otherId, noneHidden),
                spending ? habits.percentSaved() : null,
                level ? habits.level() : null,
                level ? habits.badges() : null,
                self ? progress.goals(email) : null);
    }

    @Transactional(readOnly = true)
    public PrivacySettings privacy(String email) {
        return PrivacySettings.of(requireUser(email));
    }

    @Transactional
    public PrivacySettings updatePrivacy(PrivacySettings change, String email) {
        UserModel user = requireUser(email);
        change.applyTo(user);
        return PrivacySettings.of(users.save(user));
    }

    @Transactional
    public ShowcaseResponse updatePhotos(PhotosRequest request, String email) {
        UserModel user = requireUser(email);
        if (request.avatarUrl() != null) {
            user.setAvatarUrl(request.avatarUrl().isBlank() ? null : request.avatarUrl().trim());
        }
        if (request.backgroundUrl() != null) {
            user.setBackgroundUrl(request.backgroundUrl().isBlank() ? null : request.backgroundUrl().trim());
        }
        users.save(user);
        return showcase(profiles.profileOf(user).getUsername(), email);
    }

    FollowStatus statusBetween(Long meId, Long otherId) {
        if (meId.equals(otherId)) {
            return FollowStatus.SELF;
        }
        boolean iFollow = follows.existsByFollowerIdAndFollowedId(meId, otherId);
        boolean followsMe = follows.existsByFollowerIdAndFollowedId(otherId, meId);
        if (iFollow && followsMe) return FollowStatus.MUTUAL;
        if (followsMe) return FollowStatus.FOLLOWS_YOU;
        if (iFollow) return FollowStatus.YOU_FOLLOW;
        return FollowStatus.NONE;
    }

    private BigDecimal monthSpending(UserModel owner) {
        LocalDate today = UserClock.today(null, clock);
        return expenses.sumByCategory(owner, today.withDayOfMonth(1), today).stream()
                .map(row -> Money.of((Number) row[1]))
                .reduce(Money.ZERO, BigDecimal::add);
    }

    private List<ShowcaseResponse.PostItem> postsBy(Long authorId) {
        return posts.findTop20ByAuthorIdAndStatusOrderByCreatedAtDescIdDesc(authorId, DealStatus.VISIBLE).stream()
                .map(p -> new ShowcaseResponse.PostItem(p.getId(), p.getTitle(), p.getStore(), p.getPrice(),
                        p.isHasImage(), p.getCreatedAt()))
                .toList();
    }

    private List<ShowcaseResponse.CommentItem> commentsBy(Long authorId) {
        List<DealComment> mine = comments.findTop20ByAuthorIdAndStatusOrderByCreatedAtDescIdDesc(authorId,
                DealStatus.VISIBLE);
        Map<Long, DealPost> onPosts = posts.findAllById(mine.stream().map(DealComment::getPostId).distinct().toList())
                .stream().filter(p -> p.getStatus() == DealStatus.VISIBLE)
                .collect(Collectors.toMap(DealPost::getId, p -> p));
        return mine.stream().filter(c -> onPosts.containsKey(c.getPostId()))
                .map(c -> new ShowcaseResponse.CommentItem(c.getId(), c.getPostId(),
                        onPosts.get(c.getPostId()).getTitle(), c.getBody(), c.getCreatedAt()))
                .toList();
    }

    private UserModel requireUser(String email) {
        return users.findByEmailIgnoreCase(email)
                .orElseThrow(() -> ApiException.unauthorized("User no longer exists"));
    }
}
