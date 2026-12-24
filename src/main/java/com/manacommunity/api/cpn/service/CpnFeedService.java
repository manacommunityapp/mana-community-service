package com.manacommunity.api.cpn.service;

import com.manacommunity.api.cpn.entity.CpnMemberProfile;
import com.manacommunity.api.cpn.entity.CpnPost;
import com.manacommunity.api.cpn.entity.CpnPostLike;
import com.manacommunity.api.cpn.repository.CpnMemberProfileRepository;
import com.manacommunity.api.cpn.repository.CpnPostLikeRepository;
import com.manacommunity.api.cpn.repository.CpnPostRepository;
import com.manacommunity.api.exception.ResourceNotFoundException;
import com.manacommunity.api.user.model.AppUser;
import lombok.RequiredArgsConstructor;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Duration;
import java.time.LocalDateTime;
import java.util.*;

/** The society's professional feed: residents post achievements, hiring notes and articles; others like them. */
@Service
@RequiredArgsConstructor
public class CpnFeedService {

    static final Set<String> TYPES = Set.of("ACHIEVEMENT", "HIRING", "ARTICLE", "GENERAL");

    private final CpnPostRepository posts;
    private final CpnPostLikeRepository likes;
    private final CpnMemberProfileRepository profiles;

    public record PostView(String id, String authorName, String authorHeadline, String authorTower, String authorFlat,
                           String timeAgo, String type, String content, List<String> hashtags, long reactionsCount,
                           long commentsCount, boolean hasUserLiked, boolean mine, LocalDateTime createdAt) {}

    public record CreateRequest(String type, String content, List<String> hashtags) {}

    @Transactional(readOnly = true)
    public List<PostView> feed(AppUser user, Long communityId) {
        List<CpnPost> list = posts.findTop100ByCommunityIdAndDeletedFalseOrderByCreatedAtDesc(communityId);
        if (list.isEmpty()) return List.of();
        List<Long> ids = list.stream().map(CpnPost::getId).toList();
        Map<Long, Long> counts = new HashMap<>();
        for (Object[] row : likes.countsFor(ids)) counts.put((Long) row[0], (Long) row[1]);
        Set<Long> mine = new HashSet<>(likes.likedBy(user.getId(), ids));
        return list.stream().map(p -> view(p, counts.getOrDefault(p.getId(), 0L), mine.contains(p.getId()), user.getId())).toList();
    }

    @Transactional
    public PostView create(AppUser user, Long communityId, CreateRequest req) {
        if (communityId == null) throw new IllegalStateException("Join a society to post.");
        String content = req == null || req.content() == null ? "" : req.content().trim();
        if (content.isEmpty() || content.length() > 2000) throw new IllegalArgumentException("Write up to 2000 characters.");
        String type = req.type() == null ? "GENERAL" : req.type().trim().toUpperCase(Locale.ROOT);
        if (!TYPES.contains(type)) type = "GENERAL";
        List<String> tags = req.hashtags() == null ? List.of() : req.hashtags().stream()
                .filter(Objects::nonNull).map(t -> t.trim().replaceFirst("^#", "").replaceAll("[^A-Za-z0-9_]", ""))
                .filter(t -> !t.isEmpty() && t.length() <= 30).distinct().limit(8).toList();
        Optional<CpnMemberProfile> profile = profiles.findByUserId(user.getId()).filter(pr -> communityId.equals(pr.getCommunityId()));
        String name = Optional.ofNullable(user.getFullName()).filter(n -> !n.isBlank()).orElse("Resident");
        CpnPost post = posts.save(CpnPost.builder()
                .communityId(communityId).authorUserId(user.getId())
                .authorName(profile.map(CpnMemberProfile::getFullName).filter(n -> n != null && !n.isBlank()).orElse(name))
                .authorHeadline(profile.map(CpnMemberProfile::getHeadline).orElse(null))
                .authorFlat(profile.map(CpnMemberProfile::getFlatLabel).orElse(user.getFlatNo()))
                .postType(type).content(content).hashtags(String.join(",", tags)).build());
        return view(post, 0, false, user.getId());
    }

    /** Likes or un-likes; returns whether the caller now likes the post. */
    @Transactional
    public boolean toggleLike(AppUser user, Long communityId, Long postId) {
        CpnPost post = visible(postId, communityId);
        if (likes.existsByPostIdAndUserId(post.getId(), user.getId())) {
            likes.deleteByPostIdAndUserId(post.getId(), user.getId());
            return false;
        }
        likes.save(new CpnPostLike(post.getId(), user.getId()));
        return true;
    }

    @Transactional
    public void delete(AppUser user, Long communityId, Long postId) {
        CpnPost post = visible(postId, communityId);
        boolean admin = user.hasRole("ADMIN") || user.hasRole("COMMUNITY_ADMIN") || user.hasRole("SUPER_ADMIN");
        if (!post.getAuthorUserId().equals(user.getId()) && !admin) {
            throw new AccessDeniedException("Only the author or a society admin can remove this post.");
        }
        post.setDeleted(true);
        posts.save(post);
    }

    private CpnPost visible(Long postId, Long communityId) {
        return posts.findById(postId)
                .filter(p -> !p.isDeleted() && Objects.equals(p.getCommunityId(), communityId))
                .orElseThrow(() -> new ResourceNotFoundException("Post", postId));
    }

    static String timeAgo(LocalDateTime at) {
        long m = Math.max(0, Duration.between(at, LocalDateTime.now()).toMinutes());
        if (m < 1) return "just now";
        if (m < 60) return m + "m";
        if (m < 60 * 24) return (m / 60) + "h";
        return (m / (60 * 24)) + "d";
    }

    private static PostView view(CpnPost p, long likeCount, boolean liked, Long viewerId) {
        String flat = p.getAuthorFlat() == null ? "" : p.getAuthorFlat();
        String tower = flat.contains("-") ? flat.substring(0, flat.indexOf('-')) : "";
        String unit = flat.contains("-") ? flat.substring(flat.indexOf('-') + 1) : flat;
        List<String> tags = p.getHashtags() == null || p.getHashtags().isBlank() ? List.of() : List.of(p.getHashtags().split(","));
        return new PostView(String.valueOf(p.getId()), p.getAuthorName(), p.getAuthorHeadline() == null ? "" : p.getAuthorHeadline(),
                tower, unit, timeAgo(p.getCreatedAt()), p.getPostType(), p.getContent(), tags, likeCount, 0, liked,
                p.getAuthorUserId().equals(viewerId), p.getCreatedAt());
    }
}
