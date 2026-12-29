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
    private final ProfileImageRepository images;
    private final AssetPhotoRepository assetPhotos;
    static final int MAX_PHOTO_BYTES = 1_500_000;
    private final Clock clock = Clock.systemDefaultZone();

    public ShowcaseService(UserRepository users, ProfileService profiles, FollowRepository follows,
                           UserBlockRepository blocks, AssetRepository assets, ExpenseRepository expenses,
                           DealPostRepository posts, DealCommentRepository comments, ProgressService progress,
                           ProfileImageRepository images, AssetPhotoRepository assetPhotos) {
        this.assetPhotos = assetPhotos;
        this.images = images;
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
        // Leave out the same people the follower lists leave out, so the counts match the lists.
        java.util.Set<Long> hidden = new java.util.HashSet<>(blocks.findBlockedIds(me.getId()));
        hidden.addAll(blocks.findBlockerIds(me.getId()));
        hidden.add(-1L);
        return new ShowcaseResponse(profile.getUsername(), status, true,
                photos ? owner.getAvatarUrl() : null,
                photos ? owner.getBackgroundUrl() : null,
                self || owner.sharesNetWorth() ? AssetService.summarize(owned, AssetResponse::publicView).netWorth() : null,
                shown,
                spending ? monthSpending(owner) : null,
                self || owner.sharesPosts() ? postsBy(otherId) : null,
                self || owner.sharesComments() ? commentsBy(otherId) : null,
                self ? PrivacySettings.of(owner) : null,
                follows.countFollowers(otherId, hidden), follows.countFollowing(otherId, hidden),
                spending ? habits.percentSaved() : null,
                level ? habits.level() : null,
                level ? habits.badges() : null,
                self ? progress.goals(email) : null,
                photos ? images.existsByUserIdAndKind(otherId, ProfileImage.Kind.AVATAR) : null,
                photos ? images.existsByUserIdAndKind(otherId, ProfileImage.Kind.COVER) : null);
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

    /** Saves an uploaded JPEG, PNG or WebP as the profile picture or cover, replacing the old one. */
    @Transactional
    public ShowcaseResponse uploadPhoto(ProfileImage.Kind kind, byte[] data, String email) {
        UserModel me = requireUser(email);
        if (data.length == 0 || data.length > MAX_PHOTO_BYTES) {
            throw ApiException.badRequest("Photos can be up to 1.5 MB");
        }
        String type = imageType(data);
        if (type == null) {
            throw ApiException.badRequest("Use a JPEG, PNG or WebP photo");
        }
        ProfileImage img = images.findByUserIdAndKind(me.getId(), kind).orElseGet(ProfileImage::new);
        img.setUserId(me.getId());
        img.setKind(kind);
        img.setContentType(type);
        img.setData(data);
        img.setUpdatedAt(java.time.Instant.now());
        images.save(img);
        return showcase(profiles.profileOf(me).getUsername(), email);
    }

    @Transactional
    public void removePhoto(ProfileImage.Kind kind, String email) {
        UserModel me = requireUser(email);
        images.findByUserIdAndKind(me.getId(), kind).ifPresent(images::delete);
    }

    /**
     * An asset's uploaded photo, under the asset's own rule: the owner, or someone they follow each other with when
     * the asset is shown on the profile. Anyone else gets "not found".
     */
    @Transactional(readOnly = true)
    public AssetPhoto assetPhoto(String username, Long assetId, String email) {
        UserModel me = requireUser(email);
        UserProfile profile = profiles.requireByUsername(username);
        Long otherId = profile.getUserId();
        boolean blocked = blocks.existsByBlockerIdAndBlockedId(me.getId(), otherId)
                || blocks.existsByBlockerIdAndBlockedId(otherId, me.getId());
        Asset asset = assets.findById(assetId).filter(a -> a.getUserId().equals(otherId))
                .orElseThrow(() -> ApiException.notFound("No photo"));
        FollowStatus status = statusBetween(me.getId(), otherId);
        boolean allowed = !blocked && (status == FollowStatus.SELF
                || (status.canSeeProfile() && asset.isShowOnProfile()));
        if (!allowed) {
            throw ApiException.notFound("No photo");
        }
        return assetPhotos.findByAssetId(assetId).orElseThrow(() -> ApiException.notFound("No photo"));
    }

    /** The photo, only for someone who may see this profile's photos. Anyone else gets "not found". */
    @Transactional(readOnly = true)
    public ProfileImage photo(String username, ProfileImage.Kind kind, String email) {
        UserModel me = requireUser(email);
        UserProfile profile = profiles.requireByUsername(username);
        Long otherId = profile.getUserId();
        boolean blocked = blocks.existsByBlockerIdAndBlockedId(me.getId(), otherId)
                || blocks.existsByBlockerIdAndBlockedId(otherId, me.getId());
        FollowStatus status = statusBetween(me.getId(), otherId);
        boolean allowed = !blocked && (status == FollowStatus.SELF || (status == FollowStatus.MUTUAL
                && users.findById(otherId).map(UserModel::sharesPhotos).orElse(false)));
        if (!allowed) {
            throw ApiException.notFound("No photo");
        }
        return images.findByUserIdAndKind(otherId, kind).orElseThrow(() -> ApiException.notFound("No photo"));
    }

    static String imageType(byte[] b) {
        if (b.length < 12) return null;
        if ((b[0] & 0xFF) == 0xFF && (b[1] & 0xFF) == 0xD8 && (b[2] & 0xFF) == 0xFF) return "image/jpeg";
        if ((b[0] & 0xFF) == 0x89 && b[1] == 'P' && b[2] == 'N' && b[3] == 'G') return "image/png";
        if (b[0] == 'R' && b[1] == 'I' && b[2] == 'F' && b[3] == 'F' && b[8] == 'W' && b[9] == 'E' && b[10] == 'B' && b[11] == 'P') {
            return "image/webp";
        }
        return null;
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
