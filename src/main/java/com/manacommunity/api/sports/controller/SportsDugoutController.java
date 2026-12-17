package com.manacommunity.api.sports.controller;

import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.manacommunity.api.exception.ResourceNotFoundException;
import com.manacommunity.api.service.PermissionCheckService;
import com.manacommunity.api.sports.model.SportsDirectMessage;
import com.manacommunity.api.sports.model.SportsDugoutComment;
import com.manacommunity.api.sports.model.SportsDugoutLike;
import com.manacommunity.api.sports.model.SportsDugoutPost;
import com.manacommunity.api.sports.model.SportsMatchmakingProfile;
import com.manacommunity.api.sports.repository.SportsDirectMessageRepository;
import com.manacommunity.api.sports.repository.SportsDugoutCommentRepository;
import com.manacommunity.api.sports.repository.SportsDugoutLikeRepository;
import com.manacommunity.api.sports.repository.SportsDugoutPostRepository;
import com.manacommunity.api.sports.repository.SportsEventRegistrationRepository;
import com.manacommunity.api.sports.repository.SportsMatchmakingProfileRepository;
import com.manacommunity.api.user.model.AppUser;
import com.manacommunity.api.user.repository.AppUserRepository;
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
    private final SportsMatchmakingProfileRepository matchmakingRepo;
    private final SportsEventRegistrationRepository registrationRepo;
    private final SportsDirectMessageRepository dmRepo;
    private final AppUserRepository userRepo;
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

    // ── Matchmaking (Find Players) ───────────────────────────────────────────

    @GetMapping("/matchmaking/profiles")
    public ResponseEntity<Map<String, Object>> getMatchmakingProfiles(
            @AuthenticationPrincipal UserPrincipal principal) {
        permissionCheckService.requireAnyPermission(principal, VIEW_SPORTS_MAIN);
        ResolvedUser ctx = loggedInUserService.resolveContext(principal);
        if (ctx.communityId() == null) {
            return ResponseEntity.ok(Map.of("profiles", List.of(), "playpals", List.of()));
        }

        List<SportsMatchmakingProfile> rows = matchmakingRepo.findByCommunityIdOrderByUpdatedAtDesc(ctx.communityId());
        SportsMatchmakingProfile mine = rows.stream()
                .filter(r -> Objects.equals(r.getUserId(), ctx.userId()))
                .findFirst()
                .orElse(null);

        List<String> myPlaypals = mine != null ? readStringList(mine.getPlaypalIdsJson()) : List.of();

        List<Long> profileUserIds = rows.stream()
                .map(SportsMatchmakingProfile::getUserId)
                .filter(Objects::nonNull)
                .distinct()
                .toList();
        Map<Long, Integer> matchesByUser = new HashMap<>();
        if (!profileUserIds.isEmpty()) {
            for (Object[] row : registrationRepo.countRegistrationsByUserIdIn(profileUserIds)) {
                if (row[0] instanceof Number userId && row[1] instanceof Number count) {
                    matchesByUser.put(userId.longValue(), count.intValue());
                }
            }
        }

        List<Map<String, Object>> profiles = rows.stream()
                .filter(r -> !Objects.equals(r.getUserId(), ctx.userId()))
                .map(r -> toMatchmakingMap(r, matchesByUser.getOrDefault(r.getUserId(), 0)))
                .toList();

        return ResponseEntity.ok(Map.of(
                "profiles", profiles,
                "myProfile", mine != null ? toMatchmakingMap(mine, matchesByUser.getOrDefault(mine.getUserId(), 0)) : Map.of(),
                "playpals", myPlaypals
        ));
    }

    @PutMapping("/matchmaking/profile")
    @Transactional
    public ResponseEntity<Map<String, Object>> saveMatchmakingProfile(
            @RequestBody Map<String, Object> body,
            @AuthenticationPrincipal UserPrincipal principal) {
        permissionCheckService.requireAnyPermission(principal, VIEW_SPORTS_MAIN);
        ResolvedUser ctx = loggedInUserService.resolveContext(principal);
        if (ctx.communityId() == null) {
            throw new IllegalStateException("Community context required");
        }

        SportsMatchmakingProfile profile = matchmakingRepo
                .findByCommunityIdAndUserId(ctx.communityId(), ctx.userId())
                .orElseGet(() -> SportsMatchmakingProfile.builder()
                        .communityId(ctx.communityId())
                        .userId(ctx.userId())
                        .build());

        String defaultName = ctx.user() != null && ctx.user().getFullName() != null
                ? ctx.user().getFullName() : "Community Player";
        String requestedName = body.get("playerName") != null ? String.valueOf(body.get("playerName")).trim() : "";
        profile.setDisplayName(!requestedName.isEmpty() ? requestedName : defaultName);
        profile.setFlatNo(ctx.user() != null ? ctx.user().getFlatNo() : null);
        if (body.get("location") != null) {
            String location = String.valueOf(body.get("location")).trim();
            profile.setLocation(location.isEmpty() ? null : location);
        }
        profile.setBio(body.get("bio") != null ? String.valueOf(body.get("bio")) : null);
        if (body.get("sports") != null) profile.setSportsJson(writeJson(body.get("sports")));
        if (body.get("availability") != null) profile.setPreferredDaysJson(writeJson(body.get("availability")));
        if (body.get("preferredTime") != null) {
            profile.setPreferredTime(String.valueOf(body.get("preferredTime")).trim().toUpperCase(Locale.ROOT));
        }
        if (body.get("lookingForPartner") != null) {
            profile.setLookingForPartner(Boolean.parseBoolean(String.valueOf(body.get("lookingForPartner"))));
        }

        SportsMatchmakingProfile saved = matchmakingRepo.save(profile);
        int matchesPlayed = (int) registrationRepo.countByUserId(saved.getUserId());
        return ResponseEntity.ok(toMatchmakingMap(saved, matchesPlayed));
    }

    @PostMapping("/matchmaking/playpals/{targetUserId}")
    @Transactional
    public ResponseEntity<Map<String, Object>> togglePlaypal(
            @PathVariable Long targetUserId,
            @AuthenticationPrincipal UserPrincipal principal) {
        permissionCheckService.requireAnyPermission(principal, VIEW_SPORTS_MAIN);
        ResolvedUser ctx = loggedInUserService.resolveContext(principal);
        if (ctx.communityId() == null) {
            throw new IllegalStateException("Community context required");
        }

        SportsMatchmakingProfile mine = matchmakingRepo
                .findByCommunityIdAndUserId(ctx.communityId(), ctx.userId())
                .orElseGet(() -> SportsMatchmakingProfile.builder()
                        .communityId(ctx.communityId())
                        .userId(ctx.userId())
                        .displayName(ctx.user() != null && ctx.user().getFullName() != null ? ctx.user().getFullName() : "Player")
                        .build());

        List<String> ids = new ArrayList<>(readStringList(mine.getPlaypalIdsJson()));
        String targetStr = String.valueOf(targetUserId);
        boolean added;
        if (ids.contains(targetStr)) {
            ids.remove(targetStr);
            added = false;
        } else {
            ids.add(targetStr);
            added = true;
        }
        mine.setPlaypalIdsJson(writeJson(ids));
        matchmakingRepo.save(mine);

        // Keep the connection mutual so the other player also sees the added/removed PlayPal.
        matchmakingRepo.findByCommunityIdAndUserId(ctx.communityId(), targetUserId).ifPresent(target -> {
            List<String> targetIds = new ArrayList<>(readStringList(target.getPlaypalIdsJson()));
            String myId = String.valueOf(ctx.userId());
            if (added) {
                if (!targetIds.contains(myId)) targetIds.add(myId);
            } else {
                targetIds.remove(myId);
            }
            target.setPlaypalIdsJson(writeJson(targetIds));
            matchmakingRepo.save(target);
        });

        return ResponseEntity.ok(Map.of("added", added, "playpals", ids));
    }

    // ── Direct Messages ──────────────────────────────────────────────────────

    @GetMapping("/messages/conversations")
    public ResponseEntity<List<Map<String, Object>>> getConversations(
            @AuthenticationPrincipal UserPrincipal principal) {
        permissionCheckService.requireAnyPermission(principal, VIEW_SPORTS_MAIN);
        ResolvedUser ctx = loggedInUserService.resolveContext(principal);
        if (ctx.communityId() == null) {
            return ResponseEntity.ok(List.of());
        }

        List<SportsDirectMessage> all = dmRepo.findUserMessages(ctx.communityId(), ctx.userId());
        String myName = ctx.user() != null && ctx.user().getFullName() != null
                ? ctx.user().getFullName() : "You";
        Map<Long, Map<String, Object>> convByOther = new LinkedHashMap<>();
        for (SportsDirectMessage msg : all) {
            boolean isSender = Objects.equals(msg.getSenderId(), ctx.userId());
            Long otherId = isSender ? msg.getRecipientId() : msg.getSenderId();
            String otherName = isSender ? msg.getRecipientName() : msg.getSenderName();

            Map<String, Object> conv = convByOther.get(otherId);
            if (conv == null) {
                conv = new LinkedHashMap<>();
                conv.put("id", String.valueOf(otherId));
                conv.put("participantIds", List.of(String.valueOf(ctx.userId()), String.valueOf(otherId)));
                List<Map<String, Object>> participants = new ArrayList<>();
                participants.add(participantMap(String.valueOf(ctx.userId()), myName, true));
                participants.add(participantMap(String.valueOf(otherId), otherName, false));
                conv.put("participants", participants);
                conv.put("lastMessage", msg.getContent());
                conv.put("lastMessageAt", msg.getCreatedAt());
                conv.put("unreadCount", (!isSender && !msg.isRead()) ? 1 : 0);
                conv.put("type", "DM");
                convByOther.put(otherId, conv);
            } else if (!isSender && !msg.isRead()) {
                conv.put("unreadCount", ((Integer) conv.get("unreadCount")) + 1);
            }
        }
        return ResponseEntity.ok(new ArrayList<>(convByOther.values()));
    }

    @GetMapping("/messages/{otherUserId}")
    @Transactional
    public ResponseEntity<List<Map<String, Object>>> getThread(
            @PathVariable Long otherUserId,
            @AuthenticationPrincipal UserPrincipal principal) {
        permissionCheckService.requireAnyPermission(principal, VIEW_SPORTS_MAIN);
        ResolvedUser ctx = loggedInUserService.resolveContext(principal);
        if (ctx.communityId() == null) {
            return ResponseEntity.ok(List.of());
        }

        List<SportsDirectMessage> thread = dmRepo.findThread(ctx.communityId(), ctx.userId(), otherUserId);
        for (SportsDirectMessage m : thread) {
            if (Objects.equals(m.getRecipientId(), ctx.userId()) && !m.isRead()) {
                m.setRead(true);
                dmRepo.save(m);
            }
        }
        return ResponseEntity.ok(thread.stream().map(m -> toDmMap(m, otherUserId)).toList());
    }

    @PostMapping("/messages/{otherUserId}")
    @Transactional
    public ResponseEntity<Map<String, Object>> sendMessage(
            @PathVariable Long otherUserId,
            @RequestBody Map<String, Object> body,
            @AuthenticationPrincipal UserPrincipal principal) {
        permissionCheckService.requireAnyPermission(principal, VIEW_SPORTS_MAIN);
        ResolvedUser ctx = loggedInUserService.resolveContext(principal);
        if (ctx.communityId() == null) {
            throw new IllegalStateException("Community context required");
        }

        String content = String.valueOf(body.getOrDefault("content", "")).trim();
        if (content.isEmpty()) {
            throw new IllegalArgumentException("Message content is required");
        }

        AppUser recipient = userRepo.findById(otherUserId).orElse(null);
        String recipientName = recipient != null && recipient.getFullName() != null
                ? recipient.getFullName()
                : String.valueOf(body.getOrDefault("recipientName", "Player #" + otherUserId));
        String senderName = ctx.user() != null && ctx.user().getFullName() != null
                ? ctx.user().getFullName() : "Community Player";

        SportsDirectMessage saved = dmRepo.save(SportsDirectMessage.builder()
                .communityId(ctx.communityId())
                .senderId(ctx.userId())
                .senderName(senderName)
                .recipientId(otherUserId)
                .recipientName(recipientName)
                .content(content)
                .read(false)
                .build());

        return ResponseEntity.ok(toDmMap(saved, otherUserId));
    }

    private Map<String, Object> toMatchmakingMap(SportsMatchmakingProfile p, int matchesPlayed) {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("playerId", String.valueOf(p.getUserId()));
        m.put("playerName", p.getDisplayName());
        List<?> sports = readJson(p.getSportsJson(), List.class);
        m.put("sports", sports != null ? sports : List.of());
        String location = p.getLocation() != null && !p.getLocation().isBlank()
                ? p.getLocation()
                : (p.getFlatNo() != null && !p.getFlatNo().isBlank() ? p.getFlatNo() : "Community");
        m.put("location", location);
        m.put("bio", p.getBio() != null ? p.getBio() : "");
        m.put("matchesPlayed", Math.max(0, matchesPlayed));
        m.put("rating", 0.0);
        List<?> days = readJson(p.getPreferredDaysJson(), List.class);
        m.put("availability", days != null ? days : List.of());
        m.put("preferredTime", p.getPreferredTime());
        m.put("lookingForPartner", p.isLookingForPartner());
        m.put("lastActive", p.getUpdatedAt());
        return m;
    }

    private Map<String, Object> participantMap(String playerId, String playerName, boolean isOnline) {
        Map<String, Object> participant = new LinkedHashMap<>();
        participant.put("playerId", playerId);
        participant.put("playerName", playerName != null && !playerName.isBlank() ? playerName : "Player #" + playerId);
        participant.put("isOnline", isOnline);
        return participant;
    }

    private List<String> readStringList(String json) {
        List<String> values = new ArrayList<>();
        List<?> raw = readJson(json, List.class);
        if (raw != null) {
            for (Object item : raw) {
                if (item != null) values.add(String.valueOf(item));
            }
        }
        return values;
    }

    private Map<String, Object> toDmMap(SportsDirectMessage m, Long conversationOtherId) {
        Map<String, Object> map = new LinkedHashMap<>();
        map.put("id", String.valueOf(m.getId()));
        map.put("conversationId", String.valueOf(conversationOtherId));
        map.put("senderId", String.valueOf(m.getSenderId()));
        map.put("senderName", m.getSenderName());
        map.put("content", m.getContent());
        map.put("type", "TEXT");
        map.put("readBy", m.isRead() ? List.of(String.valueOf(m.getRecipientId())) : List.of());
        map.put("createdAt", m.getCreatedAt());
        return map;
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
