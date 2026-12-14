package com.manacommunity.api.sports.controller;

import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.manacommunity.api.exception.ResourceNotFoundException;
import com.manacommunity.api.service.PermissionCheckService;
import com.manacommunity.api.sports.model.SportsDugoutComment;
import com.manacommunity.api.sports.model.SportsDugoutLike;
import com.manacommunity.api.sports.model.SportsDugoutPost;
import com.manacommunity.api.sports.repository.SportsDugoutCommentRepository;
import com.manacommunity.api.sports.repository.SportsDugoutLikeRepository;
import com.manacommunity.api.sports.repository.SportsDugoutPostRepository;
import com.manacommunity.api.user.security.UserPrincipal;
import com.manacommunity.api.user.service.LoggedInUserService;
import com.manacommunity.api.user.service.LoggedInUserService.ResolvedUser;
import lombok.RequiredArgsConstructor;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.bind.annotation.*;

import java.util.*;
import java.util.stream.Collectors;

import static com.manacommunity.api.constants.permissions.SportsPermissions.VIEW_SPORTS_MAIN;

@RestController
@RequestMapping("/api/sports/dugout")
@RequiredArgsConstructor
@PreAuthorize("isAuthenticated()")
public class SportsDugoutController {

    private final SportsDugoutPostRepository postRepo;
    private final SportsDugoutCommentRepository commentRepo;
    private final SportsDugoutLikeRepository likeRepo;
    private final LoggedInUserService loggedInUserService;
    private final PermissionCheckService permissionCheckService;
    private final ObjectMapper objectMapper;

    @GetMapping("/posts")
    public ResponseEntity<List<Map<String, Object>>> getPosts(
            @RequestParam(required = false) String sport,
            @AuthenticationPrincipal UserPrincipal principal) {
        permissionCheckService.requireAnyPermission(principal, VIEW_SPORTS_MAIN);
        ResolvedUser ctx = loggedInUserService.resolveContext(principal);
        if (ctx.communityId() == null) {
            return ResponseEntity.ok(List.of());
        }

        List<SportsDugoutPost> posts = (sport != null && !sport.isBlank() && !"ALL".equalsIgnoreCase(sport))
                ? postRepo.findByCommunityIdAndSportIgnoreCaseOrderByCreatedAtDesc(ctx.communityId(), sport.trim())
                : postRepo.findByCommunityIdOrderByCreatedAtDesc(ctx.communityId());

        Set<Long> likedIds = posts.isEmpty()
                ? Set.of()
                : likeRepo.findByUserIdAndPostIdIn(ctx.userId(), posts.stream().map(SportsDugoutPost::getId).toList())
                        .stream().map(SportsDugoutLike::getPostId).collect(Collectors.toSet());

        return ResponseEntity.ok(posts.stream().map(p -> toPostMap(p, likedIds.contains(p.getId()))).toList());
    }

    @PostMapping("/posts")
    @Transactional
    public ResponseEntity<Map<String, Object>> createPost(
            @RequestBody Map<String, Object> body,
            @AuthenticationPrincipal UserPrincipal principal) {
        permissionCheckService.requireAnyPermission(principal, VIEW_SPORTS_MAIN);
        ResolvedUser ctx = loggedInUserService.resolveContext(principal);
        if (ctx.communityId() == null) {
            throw new IllegalStateException("Community context required");
        }

        String title = String.valueOf(body.getOrDefault("title", "")).trim();
        String content = String.valueOf(body.getOrDefault("content", "")).trim();
        if (title.isEmpty() || content.isEmpty()) {
            throw new IllegalArgumentException("Title and content are required");
        }

        String type = String.valueOf(body.getOrDefault("type", "DISCUSSION")).trim().toUpperCase(Locale.ROOT);
        String sport = String.valueOf(body.getOrDefault("sport", "CRICKET")).trim().toUpperCase(Locale.ROOT);
        String scorecardJson = body.get("scorecard") != null ? writeJson(body.get("scorecard")) : null;
        String tagsJson = body.get("tags") != null ? writeJson(body.get("tags")) : "[]";

        String authorName = ctx.user() != null && ctx.user().getFullName() != null
                ? ctx.user().getFullName()
                : "Community Member";

        SportsDugoutPost saved = postRepo.save(SportsDugoutPost.builder()
                .communityId(ctx.communityId())
                .authorId(ctx.userId())
                .authorName(authorName)
                .postType(type)
                .sport(sport)
                .title(title)
                .content(content)
                .scorecardJson(scorecardJson)
                .tagsJson(tagsJson)
                .build());

        return ResponseEntity.ok(toPostMap(saved, false));
    }

    @PostMapping("/posts/{postId}/like")
    @Transactional
    public ResponseEntity<Map<String, Object>> toggleLike(
            @PathVariable Long postId,
            @AuthenticationPrincipal UserPrincipal principal) {
        permissionCheckService.requireAnyPermission(principal, VIEW_SPORTS_MAIN);
        ResolvedUser ctx = loggedInUserService.resolveContext(principal);
        SportsDugoutPost post = postRepo.findById(postId)
                .orElseThrow(() -> new ResourceNotFoundException("DugoutPost", postId));

        Optional<SportsDugoutLike> existing = likeRepo.findByPostIdAndUserId(postId, ctx.userId());
        boolean liked;
        if (existing.isPresent()) {
            likeRepo.delete(existing.get());
            post.setLikesCount(Math.max(0, post.getLikesCount() - 1));
            liked = false;
        } else {
            likeRepo.save(SportsDugoutLike.builder().postId(postId).userId(ctx.userId()).build());
            post.setLikesCount(post.getLikesCount() + 1);
            liked = true;
        }
        postRepo.save(post);
        return ResponseEntity.ok(Map.of("liked", liked, "likes", post.getLikesCount()));
    }

    @GetMapping("/posts/{postId}/comments")
    public ResponseEntity<List<Map<String, Object>>> getComments(
            @PathVariable Long postId,
            @AuthenticationPrincipal UserPrincipal principal) {
        permissionCheckService.requireAnyPermission(principal, VIEW_SPORTS_MAIN);
        return ResponseEntity.ok(commentRepo.findByPostIdOrderByCreatedAtAsc(postId).stream()
                .map(c -> {
                    Map<String, Object> m = new LinkedHashMap<>();
                    m.put("id", String.valueOf(c.getId()));
                    m.put("postId", String.valueOf(c.getPostId()));
                    m.put("authorId", String.valueOf(c.getAuthorId()));
                    m.put("authorName", c.getAuthorName());
                    m.put("content", c.getContent());
                    m.put("createdAt", c.getCreatedAt());
                    return m;
                }).toList());
    }

    @PostMapping("/posts/{postId}/comments")
    @Transactional
    public ResponseEntity<Map<String, Object>> addComment(
            @PathVariable Long postId,
            @RequestBody Map<String, Object> body,
            @AuthenticationPrincipal UserPrincipal principal) {
        permissionCheckService.requireAnyPermission(principal, VIEW_SPORTS_MAIN);
        ResolvedUser ctx = loggedInUserService.resolveContext(principal);
        SportsDugoutPost post = postRepo.findById(postId)
                .orElseThrow(() -> new ResourceNotFoundException("DugoutPost", postId));

        String content = String.valueOf(body.getOrDefault("content", "")).trim();
        if (content.isEmpty()) {
            throw new IllegalArgumentException("Comment content is required");
        }
        String authorName = ctx.user() != null && ctx.user().getFullName() != null
                ? ctx.user().getFullName()
                : "Community Member";

        SportsDugoutComment saved = commentRepo.save(SportsDugoutComment.builder()
                .postId(postId)
                .authorId(ctx.userId())
                .authorName(authorName)
                .content(content)
                .build());
        post.setCommentsCount(post.getCommentsCount() + 1);
        postRepo.save(post);

        Map<String, Object> m = new LinkedHashMap<>();
        m.put("id", String.valueOf(saved.getId()));
        m.put("postId", String.valueOf(saved.getPostId()));
        m.put("authorId", String.valueOf(saved.getAuthorId()));
        m.put("authorName", saved.getAuthorName());
        m.put("content", saved.getContent());
        m.put("createdAt", saved.getCreatedAt());
        return ResponseEntity.ok(m);
    }

    @PostMapping("/posts/{postId}/share")
    @Transactional
    public ResponseEntity<Map<String, Object>> incrementShare(
            @PathVariable Long postId,
            @AuthenticationPrincipal UserPrincipal principal) {
        permissionCheckService.requireAnyPermission(principal, VIEW_SPORTS_MAIN);
        SportsDugoutPost post = postRepo.findById(postId)
                .orElseThrow(() -> new ResourceNotFoundException("DugoutPost", postId));
        post.setSharesCount(post.getSharesCount() + 1);
        postRepo.save(post);
        return ResponseEntity.ok(Map.of("shares", post.getSharesCount()));
    }

    private Map<String, Object> toPostMap(SportsDugoutPost p, boolean likedByMe) {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("id", String.valueOf(p.getId()));
        m.put("type", p.getPostType());
        m.put("authorId", String.valueOf(p.getAuthorId()));
        m.put("authorName", p.getAuthorName());
        m.put("sport", p.getSport());
        m.put("title", p.getTitle());
        m.put("content", p.getContent());
        m.put("scorecard", readJson(p.getScorecardJson(), Map.class));
        List<?> tags = readJson(p.getTagsJson(), List.class);
        m.put("tags", tags != null ? tags : List.of());
        m.put("likes", p.getLikesCount());
        m.put("comments", p.getCommentsCount());
        m.put("shares", p.getSharesCount());
        m.put("likedByMe", likedByMe);
        m.put("createdAt", p.getCreatedAt());
        return m;
    }

    private String writeJson(Object val) {
        try {
            return objectMapper.writeValueAsString(val);
        } catch (Exception e) {
            return null;
        }
    }

    private <T> T readJson(String json, Class<T> type) {
        if (json == null || json.isBlank()) return null;
        try {
            return objectMapper.readValue(json, type);
        } catch (Exception e) {
            return null;
        }
    }
}
