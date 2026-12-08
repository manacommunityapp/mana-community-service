package com.manacommunity.api.sports.scorecard;

import com.manacommunity.api.sports.dto.CricketCareerStatsResponse;
import com.manacommunity.api.user.model.AppUser;
import com.manacommunity.api.user.security.UserPrincipal;
import com.manacommunity.api.user.service.LoggedInUserService;
import jakarta.persistence.*;
import lombok.*;
import lombok.extern.slf4j.Slf4j;
import org.springframework.http.*;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.multipart.*;

import java.math.BigDecimal;
import java.time.*;
import java.util.*;
import java.util.stream.Collectors;

// ── Scorecard Controller ──────────────────────────────────────
@Slf4j
@RestController
@RequestMapping("/api/sports/matches/{matchId}")
@RequiredArgsConstructor
class ScorecardController {

    @PersistenceContext private final EntityManager em;
    private final LoggedInUserService loggedInUserService;
    private final org.springframework.context.ApplicationEventPublisher events;

    /** GET /api/sports/matches/{matchId}/participants — match roster / race entrants for scorer pickers */
    @GetMapping("/participants")
    @PreAuthorize("isAuthenticated()")
    public ResponseEntity<List<Map<String, Object>>> getMatchParticipants(@PathVariable Long matchId) {
        @SuppressWarnings("unchecked")
        List<Object[]> rows = em.createNativeQuery(
            "SELECT DISTINCT p.id, p.user_id, COALESCE(u.full_name, p.player_name, 'Player') AS player_name, " +
            "p.assigned_team_id, COALESCE(t.team_name, '') AS team_name " +
            "FROM sports_tournament_match stm " +
            "JOIN sports_auction_player p ON (" +
            "  p.assigned_team_id IN (stm.team_a_id, stm.team_b_id) " +
            "  OR (stm.team_a_id IS NULL AND stm.team_b_id IS NULL AND p.config_id = stm.config_id)" +
            ") " +
            "LEFT JOIN sports_auction_team t ON t.id = p.assigned_team_id " +
            "LEFT JOIN app_user u ON u.id = p.user_id " +
            "WHERE stm.id = :matchId " +
            "ORDER BY team_name ASC, player_name ASC")
            .setParameter("matchId", matchId)
            .getResultList();

        List<Map<String, Object>> result = new ArrayList<>();
        for (Object[] row : rows) {
            Map<String, Object> item = new LinkedHashMap<>();
            item.put("playerId", ((Number) row[0]).longValue());
            item.put("userId", row[1] instanceof Number n ? n.longValue() : null);
            item.put("playerName", row[2] != null ? row[2].toString() : "Player");
            item.put("teamId", row[3] instanceof Number n ? n.longValue() : null);
            item.put("teamName", row[4] != null ? row[4].toString() : "");
            result.add(item);
        }
        return ResponseEntity.ok(result);
    }

    /** GET /api/sports/matches/{matchId}/scorecard */
    @GetMapping("/scorecard")
    public ResponseEntity<Map<String, Object>> getScorecard(@PathVariable Long matchId) {
        @SuppressWarnings("unchecked")
        List<Object[]> rows = em.createNativeQuery(
            "SELECT id, result, mom_player_id, mom_player_name, mom_contribution " +
            "FROM cricket_scorecard WHERE match_id = :id LIMIT 1")
            .setParameter("id", matchId)
            .getResultList();
        if (rows.isEmpty()) {
            return ResponseEntity.notFound().build();
        }
        return ResponseEntity.ok(buildScorecardDto(rows.get(0), matchId));
    }

    /** PUT /api/sports/matches/{matchId}/scorecard — admin/scorer only */
    @PutMapping("/scorecard")
    @Transactional
    @PreAuthorize("hasAnyRole('ADMIN','SUPER_ADMIN','SPORTS_ADMIN','SPORTS_REFEREE','MODERATOR')")
    public ResponseEntity<Map<String, Object>> saveScorecard(
            @PathVariable Long matchId,
            @RequestBody Map<String, Object> body) {
        String result = body.get("result") != null ? body.get("result").toString() : null;
        @SuppressWarnings("unchecked")
        Map<String, Object> mom = body.get("manOfMatch") instanceof Map<?, ?> m
            ? (Map<String, Object>) m : null;
        Long momPlayerId = mom != null && mom.get("playerId") != null
            ? Long.parseLong(mom.get("playerId").toString()) : null;
        String momPlayerName = mom != null && mom.get("playerName") != null
            ? mom.get("playerName").toString()
            : (mom != null && mom.get("name") != null
                ? mom.get("name").toString()
                : (body.get("manOfMatchName") != null ? body.get("manOfMatchName").toString() : null));
        String momContribution = mom != null && mom.get("contribution") != null
            ? mom.get("contribution").toString() : (mom != null && mom.get("performance") != null ? mom.get("performance").toString() : null);

        @SuppressWarnings("unchecked")
        List<Number> existingIds = em.createNativeQuery(
            "SELECT id FROM cricket_scorecard WHERE match_id = :id LIMIT 1")
            .setParameter("id", matchId)
            .getResultList();

        Long scorecardId;
        if (existingIds.isEmpty()) {
            Object insertedId = em.createNativeQuery(
                "INSERT INTO cricket_scorecard (match_id, result, mom_player_id, mom_player_name, mom_contribution) " +
                "VALUES (:m, :res, :mpid, :mname, :mcontrib) RETURNING id")
                .setParameter("m", matchId)
                .setParameter("res", result)
                .setParameter("mpid", momPlayerId)
                .setParameter("mname", momPlayerName)
                .setParameter("mcontrib", momContribution)
                .getSingleResult();
            scorecardId = ((Number) insertedId).longValue();
        } else {
            scorecardId = existingIds.get(0).longValue();
            em.createNativeQuery(
                "UPDATE cricket_scorecard SET result = :res, mom_player_id = :mpid, " +
                "mom_player_name = :mname, mom_contribution = :mcontrib WHERE id = :id")
                .setParameter("res", result)
                .setParameter("mpid", momPlayerId)
                .setParameter("mname", momPlayerName)
                .setParameter("mcontrib", momContribution)
                .setParameter("id", scorecardId)
                .executeUpdate();
        }

        upsertInningsIfPresent(scorecardId, 1, body.get("firstInnings"));
        upsertInningsIfPresent(scorecardId, 2, body.get("secondInnings"));
        return getScorecard(matchId);
    }

    @SuppressWarnings("unchecked")
    private void upsertInningsIfPresent(Long scorecardId, int inningsNo, Object inningsObj) {
        if (!(inningsObj instanceof Map<?, ?> rawInnings)) return;
        Map<String, Object> inn = (Map<String, Object>) rawInnings;
        em.createNativeQuery("DELETE FROM batting_entry WHERE scorecard_id = :sc AND innings_no = :n")
            .setParameter("sc", scorecardId).setParameter("n", inningsNo).executeUpdate();
        em.createNativeQuery("DELETE FROM bowling_entry WHERE scorecard_id = :sc AND innings_no = :n")
            .setParameter("sc", scorecardId).setParameter("n", inningsNo).executeUpdate();

        String teamName = inn.get("battingTeamName") != null ? inn.get("battingTeamName").toString() : null;
        int totalRuns = toInt(inn.get("totalRuns"));
        int wickets = toInt(inn.get("wickets"));
        String overs = inn.get("overs") != null ? inn.get("overs").toString() : "0.0";
        int extras = toInt(inn.get("extras"));

        if (inn.get("batting") instanceof List<?> battingList) {
            int pos = 1;
            for (Object item : battingList) {
                if (!(item instanceof Map<?, ?> b)) continue;
                int runs = toInt(b.get("runs"));
                int balls = toInt(b.get("balls"));
                double sr = balls > 0 ? Math.round((runs * 10000.0) / balls) / 100.0 : 0.0;
                em.createNativeQuery(
                    "INSERT INTO batting_entry (scorecard_id, innings_no, batting_team_name, total_runs, wickets, overs, extras, " +
                    "player_name, runs, balls, fours, sixes, strike_rate, dismissal, is_not_out, position) " +
                    "VALUES (:sc, :n, :team, :tr, :wk, :ov, :ex, :pname, :r, :b, :f, :s, :sr, :dis, :no, :pos)")
                    .setParameter("sc", scorecardId).setParameter("n", inningsNo)
                    .setParameter("team", teamName).setParameter("tr", totalRuns)
                    .setParameter("wk", wickets).setParameter("ov", overs).setParameter("ex", extras)
                    .setParameter("pname", b.get("playerName") != null ? b.get("playerName").toString() : "Batter")
                    .setParameter("r", runs).setParameter("b", balls)
                    .setParameter("f", toInt(b.get("fours"))).setParameter("s", toInt(b.get("sixes")))
                    .setParameter("sr", BigDecimal.valueOf(sr))
                    .setParameter("dis", b.get("dismissal") != null ? b.get("dismissal").toString() : null)
                    .setParameter("no", Boolean.TRUE.equals(b.get("isNotOut")))
                    .setParameter("pos", b.get("position") != null ? toInt(b.get("position")) : pos)
                    .executeUpdate();
                pos++;
            }
        }

        if (inn.get("bowling") instanceof List<?> bowlingList) {
            for (Object item : bowlingList) {
                if (!(item instanceof Map<?, ?> bw)) continue;
                double ovVal = bw.get("overs") instanceof Number n ? n.doubleValue() : 0.0;
                int bwRuns = toInt(bw.get("runs"));
                double econ = ovVal > 0 ? Math.round((bwRuns * 100.0) / ovVal) / 100.0 : 0.0;
                em.createNativeQuery(
                    "INSERT INTO bowling_entry (scorecard_id, innings_no, player_name, overs, maidens, runs, wickets, wides, no_balls, economy) " +
                    "VALUES (:sc, :n, :pname, :ov, :md, :r, :wk, :wd, :nb, :ec)")
                    .setParameter("sc", scorecardId).setParameter("n", inningsNo)
                    .setParameter("pname", bw.get("playerName") != null ? bw.get("playerName").toString() : "Bowler")
                    .setParameter("ov", BigDecimal.valueOf(ovVal))
                    .setParameter("md", toInt(bw.get("maidens")))
                    .setParameter("r", bwRuns).setParameter("wk", toInt(bw.get("wickets")))
                    .setParameter("wd", toInt(bw.get("wides"))).setParameter("nb", toInt(bw.get("noBalls")))
                    .setParameter("ec", BigDecimal.valueOf(econ))
                    .executeUpdate();
            }
        }
    }

    private Map<String, Object> buildScorecardDto(Object[] sc, Long matchId) {
        Long scId = ((Number) sc[0]).longValue();
        Map<String, Object> dto = new LinkedHashMap<>();
        dto.put("matchId", matchId);
        dto.put("result", sc[1]);
        dto.put("manOfMatch", buildMom(sc[2], sc[3], sc[4]));

        Map<String, Object> first = buildInnings(scId, 1);
        Map<String, Object> second = buildInnings(scId, 2);
        dto.put("firstInnings", first);
        dto.put("secondInnings", second);
        List<Map<String, Object>> innings = new ArrayList<>();
        if (first != null) innings.add(first);
        if (second != null) innings.add(second);
        dto.put("innings", innings);
        return dto;
    }

    private Map<String, Object> buildMom(Object pid, Object name, Object contrib) {
        if (pid == null && name == null) return null;
        Map<String, Object> mom = new LinkedHashMap<>();
        mom.put("playerId", pid);
        mom.put("playerName", name != null ? name : "");
        mom.put("contribution", contrib != null ? contrib : "");
        return mom;
    }

    @SuppressWarnings("unchecked")
    private Map<String, Object> buildInnings(Long scId, int inningsNum) {
        List<Object[]> batting = em.createNativeQuery(
            "SELECT id, batting_team_name, total_runs, wickets, overs, extras, player_name, runs, balls, fours, sixes, strike_rate, dismissal, is_not_out, position " +
            "FROM batting_entry WHERE scorecard_id = :id AND innings_no = :n ORDER BY position ASC")
            .setParameter("id", scId).setParameter("n", inningsNum).getResultList();
        List<Object[]> bowling = em.createNativeQuery(
            "SELECT id, player_name, overs, maidens, runs, wickets, economy, wides, no_balls " +
            "FROM bowling_entry WHERE scorecard_id = :id AND innings_no = :n ORDER BY id ASC")
            .setParameter("id", scId).setParameter("n", inningsNum).getResultList();
        if (batting.isEmpty() && bowling.isEmpty()) return null;

        String teamName = batting.isEmpty() || batting.get(0)[1] == null ? "" : batting.get(0)[1].toString();
        int runs = batting.isEmpty() ? 0 : toInt(batting.get(0)[2]);
        int wickets = batting.isEmpty() ? 0 : toInt(batting.get(0)[3]);
        String overs = batting.isEmpty() || batting.get(0)[4] == null ? "" : batting.get(0)[4].toString();

        return Map.of(
            "inningsNumber", inningsNum,
            "battingTeamName", teamName,
            "totalRuns", runs,
            "wickets", wickets,
            "overs", overs,
            "batting", batting.stream().map(this::toBattingDto).collect(Collectors.toList()),
            "bowling", bowling.stream().map(this::toBowlingDto).collect(Collectors.toList())
        );
    }

    private Map<String, Object> toBattingDto(Object[] b) {
        return mapOf(
            "id", b[0], "playerName", b[6],
            "runs", toInt(b[7]), "balls", toInt(b[8]),
            "fours", toInt(b[9]), "sixes", toInt(b[10]),
            "strikeRate", b[11] != null ? ((Number) b[11]).doubleValue() : 0.0,
            "dismissal", b[12], "isNotOut", Boolean.TRUE.equals(b[13]),
            "position", toInt(b[14])
        );
    }

    private Map<String, Object> toBowlingDto(Object[] b) {
        return mapOf(
            "id", b[0], "playerName", b[1],
            "overs", b[2] != null ? ((Number) b[2]).doubleValue() : 0.0,
            "maidens", toInt(b[3]),
            "runs", toInt(b[4]), "wickets", toInt(b[5]),
            "economy", b[6] != null ? ((Number) b[6]).doubleValue() : 0.0,
            "wides", toInt(b[7]), "noBalls", toInt(b[8])
        );
    }

    private static int toInt(Object o) {
        return o instanceof Number n ? n.intValue() : 0;
    }

    @SafeVarargs
    private static Map<String, Object> mapOf(Object... kv) {
        Map<String, Object> m = new LinkedHashMap<>();
        for (int i = 0; i < kv.length - 1; i += 2) m.put((String) kv[i], kv[i + 1]);
        return m;
    }
}

// ── Photo Controller ─────────────────────────────────────────
@Slf4j
@RestController
@RequestMapping("/api/sports/matches/{matchId}/photos")
@RequiredArgsConstructor
class MatchPhotoController {
    private static final long MAX_PHOTO_SIZE = 10 * 1024 * 1024L; // 10 MB
    @PersistenceContext private final EntityManager em;
    private final LoggedInUserService loggedInUserService;
    private final org.springframework.web.multipart.MultipartResolver multipartResolver;
    private final com.manacommunity.api.media.service.MimeTypeDetector mimeDetector;
    @org.springframework.beans.factory.annotation.Value("${app.upload.base-url:http://localhost:8082}") private String baseUrl;
    @org.springframework.beans.factory.annotation.Value("${app.upload.dir:uploads}") private String uploadDir;

    @GetMapping
    public ResponseEntity<List<Map<String, Object>>> getPhotos(@PathVariable Long matchId,
            @AuthenticationPrincipal UserPrincipal principal) {
        Long currentUserId = principal != null ? loggedInUserService.resolve(principal).getId() : -1L;
        @SuppressWarnings("unchecked")
        List<Object[]> photos = em.createNativeQuery(
            "SELECT mp.id, mp.image_url, mp.caption, mp.like_count, mp.uploaded_by_id, " +
            "COALESCE(u.full_name, 'Resident') AS uploader_name, mp.created_at, " +
            "EXISTS(SELECT 1 FROM match_photo_like mpl WHERE mpl.photo_id = mp.id AND mpl.user_id = :uid) AS is_liked " +
            "FROM match_photo mp " +
            "LEFT JOIN app_user u ON u.id = mp.uploaded_by_id " +
            "WHERE mp.match_id = :matchId " +
            "ORDER BY mp.created_at DESC")
            .setParameter("uid", currentUserId)
            .setParameter("matchId", matchId)
            .getResultList();

        List<Map<String, Object>> result = new ArrayList<>();
        for (Object[] row : photos) {
            result.add(toDto(row, matchId));
        }
        return ResponseEntity.ok(result);
    }

    @PostMapping(consumes = MediaType.MULTIPART_FORM_DATA_VALUE)
    @Transactional
    @PreAuthorize("isAuthenticated()")
    public ResponseEntity<Map<String, Object>> uploadPhoto(
            @PathVariable Long matchId,
            @RequestParam("file") MultipartFile file,
            @RequestParam(required = false) String caption,
            @AuthenticationPrincipal UserPrincipal principal) {
        AppUser user = loggedInUserService.resolve(principal);

        if (file == null || file.isEmpty()) {
            return ResponseEntity.badRequest().body(Map.of("error", "File must not be empty"));
        }
        if (file.getSize() > MAX_PHOTO_SIZE) {
            return ResponseEntity.badRequest().body(Map.of("error", "File exceeds the 10 MB limit"));
        }
        String detectedMime = mimeDetector.detect(file);
        if (!detectedMime.startsWith("image/")) {
            return ResponseEntity.badRequest().body(Map.of("error", "Only image files are allowed"));
        }
        String ext = "." + mimeDetector.toExtension(detectedMime);

        try {
            String filename = java.util.UUID.randomUUID() + ext;
            java.nio.file.Path dir = java.nio.file.Paths.get(uploadDir, "sports", "photos");
            java.nio.file.Files.createDirectories(dir);
            file.transferTo(dir.resolve(filename).toFile());
            String url = baseUrl + "/uploads/sports/photos/" + filename;

            Object[] saved = (Object[]) em.createNativeQuery(
                "INSERT INTO match_photo (match_id, uploaded_by_id, image_url, caption, like_count, created_at) " +
                "VALUES (:m, :uid, :url, :cap, 0, NOW()) " +
                "RETURNING id, image_url, caption, like_count, uploaded_by_id, created_at")
                .setParameter("m", matchId)
                .setParameter("uid", user.getId())
                .setParameter("url", url)
                .setParameter("cap", caption)
                .getSingleResult();

            Object[] dtoRow = new Object[] {
                saved[0], saved[1], saved[2], saved[3], saved[4],
                user.getFullName() != null ? user.getFullName() : "Resident",
                saved[5], Boolean.FALSE
            };
            return ResponseEntity.status(201).body(toDto(dtoRow, matchId));
        } catch (Exception e) {
            log.error("Photo upload failed", e);
            return ResponseEntity.status(500).build();
        }
    }

    @PostMapping("/{photoId}/like")
    @Transactional
    @PreAuthorize("isAuthenticated()")
    public ResponseEntity<Void> toggleLike(@PathVariable Long matchId,
            @PathVariable Long photoId,
            @AuthenticationPrincipal UserPrincipal principal) {
        AppUser user = loggedInUserService.resolve(principal);
        Number count = (Number) em.createNativeQuery(
            "SELECT COUNT(*) FROM match_photo_like WHERE photo_id = :p AND user_id = :u")
            .setParameter("p", photoId).setParameter("u", user.getId()).getSingleResult();
        if (count != null && count.longValue() > 0) {
            em.createNativeQuery("DELETE FROM match_photo_like WHERE photo_id = :p AND user_id = :u")
                .setParameter("p", photoId).setParameter("u", user.getId()).executeUpdate();
            em.createNativeQuery("UPDATE match_photo SET like_count = GREATEST(like_count - 1, 0) WHERE id = :id AND match_id = :m")
                .setParameter("id", photoId).setParameter("m", matchId).executeUpdate();
        } else {
            em.createNativeQuery("INSERT INTO match_photo_like (photo_id, user_id) VALUES (:p, :u) ON CONFLICT DO NOTHING")
                .setParameter("p", photoId).setParameter("u", user.getId()).executeUpdate();
            em.createNativeQuery("UPDATE match_photo SET like_count = like_count + 1 WHERE id = :id AND match_id = :m")
                .setParameter("id", photoId).setParameter("m", matchId).executeUpdate();
        }
        return ResponseEntity.ok().build();
    }

    @DeleteMapping("/{photoId}")
    @Transactional
    @PreAuthorize("isAuthenticated()")
    public ResponseEntity<Void> deletePhoto(@PathVariable Long matchId,
            @PathVariable Long photoId,
            @AuthenticationPrincipal UserPrincipal principal) {
        AppUser user = loggedInUserService.resolve(principal);
        int deleted = em.createNativeQuery(
            "DELETE FROM match_photo WHERE id = :id AND match_id = :m AND uploaded_by_id = :uid")
            .setParameter("id", photoId).setParameter("m", matchId).setParameter("uid", user.getId()).executeUpdate();
        return deleted > 0 ? ResponseEntity.noContent().build() : ResponseEntity.status(403).build();
    }

    private Map<String, Object> toDto(Object[] row, Long matchId) {
        Long pid = ((Number) row[0]).longValue();
        String imageUrl = row[1] != null ? row[1].toString() : "";
        String caption = row[2] != null ? row[2].toString() : "";
        int likeCount = row[3] instanceof Number n ? n.intValue() : 0;
        long uploadedById = row[4] instanceof Number n ? n.longValue() : 0L;
        String uploaderName = row[5] != null ? row[5].toString() : "Resident";
        Object createdAt = row[6];
        boolean isLiked = Boolean.TRUE.equals(row[7]);

        Map<String, Object> dto = new LinkedHashMap<>();
        dto.put("id", pid);
        dto.put("matchId", matchId);
        dto.put("imageUrl", imageUrl);
        dto.put("url", imageUrl);
        dto.put("caption", caption);
        dto.put("likeCount", likeCount);
        dto.put("isLiked", isLiked);
        dto.put("uploaderName", uploaderName);
        dto.put("uploadedById", uploadedById);
        dto.put("createdAt", createdAt);
        return dto;
    }
}

// ── Ratings Controller ────────────────────────────────────────
@Slf4j
@RestController
@RequestMapping("/api/sports/matches/{matchId}/ratings")
@RequiredArgsConstructor
class MatchRatingController {
    @PersistenceContext private final EntityManager em;
    private final LoggedInUserService loggedInUserService;

    @GetMapping
    public ResponseEntity<Map<String, Object>> getRatings(@PathVariable Long matchId,
            @AuthenticationPrincipal UserPrincipal principal) {
        Long currentUserId = principal != null ? loggedInUserService.resolve(principal).getId() : null;
        boolean hasRated = false;
        if (currentUserId != null) {
            Number ratedCount = (Number) em.createNativeQuery(
                "SELECT COUNT(*) FROM match_player_rating WHERE match_id = :m AND rater_id = :u")
                .setParameter("m", matchId).setParameter("u", currentUserId).getSingleResult();
            hasRated = ratedCount != null && ratedCount.longValue() > 0;
        }

        // Resolve match roster players via the tournament match's assigned teams
        @SuppressWarnings("unchecked")
        List<Object[]> playerRows = em.createNativeQuery(
            "SELECT DISTINCT u.id, COALESCE(u.full_name, p.player_name, 'Player') AS player_name " +
            "FROM sports_tournament_match stm " +
            "JOIN sports_auction_player p ON p.assigned_team_id IN (stm.team_a_id, stm.team_b_id) " +
            "JOIN app_user u ON u.id = p.user_id " +
            "WHERE stm.id = :m " +
            "ORDER BY player_name ASC")
            .setParameter("m", matchId)
            .getResultList();

        // Aggregate ratings for this match in one query
        @SuppressWarnings("unchecked")
        List<Object[]> aggRows = em.createNativeQuery(
            "SELECT rated_player_id, AVG(stars), COUNT(*), COALESCE(BOOL_OR(is_man_of_match), false) " +
            "FROM match_player_rating WHERE match_id = :m GROUP BY rated_player_id")
            .setParameter("m", matchId)
            .getResultList();

        Map<Long, Object[]> aggByPlayer = new HashMap<>();
        long totalVotes = 0L;
        for (Object[] agg : aggRows) {
            if (agg[0] instanceof Number pidNum) {
                aggByPlayer.put(pidNum.longValue(), agg);
                if (agg[2] instanceof Number cnt) {
                    totalVotes += cnt.longValue();
                }
            }
        }

        boolean userIsParticipant = false;
        List<Map<String, Object>> playerDtos = new ArrayList<>();
        for (Object[] row : playerRows) {
            Long pid = ((Number) row[0]).longValue();
            if (currentUserId != null && pid.equals(currentUserId)) {
                userIsParticipant = true;
            }
            Object[] agg = aggByPlayer.get(pid);
            double avgRating = (agg != null && agg[1] instanceof Number n) ? n.doubleValue() : 0.0;
            long ratingCount = (agg != null && agg[2] instanceof Number n) ? n.longValue() : 0L;
            boolean isMom = agg != null && Boolean.TRUE.equals(agg[3]);

            Map<String, Object> pd = new LinkedHashMap<>();
            pd.put("playerId", pid);
            pd.put("userId", pid);
            pd.put("playerName", row[1] != null ? row[1].toString() : "Player");
            pd.put("averageRating", avgRating);
            pd.put("ratingCount", ratingCount);
            pd.put("isManOfMatch", isMom);
            playerDtos.add(pd);
        }

        boolean canRate = currentUserId != null && !hasRated && userIsParticipant;

        // Man of the Match (most votes)
        @SuppressWarnings("unchecked")
        List<Object[]> momVotes = em.createNativeQuery(
            "SELECT r.rated_player_id, COALESCE(u.full_name, 'Player'), COUNT(*) AS vote_cnt " +
            "FROM match_player_rating r " +
            "LEFT JOIN app_user u ON u.id = r.rated_player_id " +
            "WHERE r.match_id = :m AND r.is_man_of_match = true " +
            "GROUP BY r.rated_player_id, u.full_name " +
            "ORDER BY vote_cnt DESC LIMIT 1")
            .setParameter("m", matchId)
            .getResultList();

        Map<String, Object> mom = null;
        if (!momVotes.isEmpty()) {
            Object[] top = momVotes.get(0);
            mom = new LinkedHashMap<>();
            mom.put("playerId", ((Number) top[0]).longValue());
            mom.put("playerName", top[1] != null ? top[1].toString() : "Player");
            mom.put("voteCount", ((Number) top[2]).longValue());
        }

        Map<String, Object> response = new LinkedHashMap<>();
        response.put("matchId", matchId);
        response.put("totalVotes", totalVotes);
        response.put("canRate", canRate);
        response.put("hasRated", hasRated);
        response.put("players", playerDtos);
        response.put("manOfMatch", mom != null ? mom : Map.of());
        if (mom != null) {
            response.put("mvpUserId", mom.get("playerId"));
            response.put("mvpName", mom.get("playerName"));
        }
        return ResponseEntity.ok(response);
    }

    @PostMapping
    @Transactional
    @PreAuthorize("isAuthenticated()")
    public ResponseEntity<Void> submitRatings(@PathVariable Long matchId,
            @RequestBody Map<String, Object> body,
            @AuthenticationPrincipal UserPrincipal principal) {
        AppUser user = loggedInUserService.resolve(principal);
        @SuppressWarnings("unchecked")
        List<Map<String, Object>> ratings = (List<Map<String, Object>>) body.get("ratings");
        if (ratings == null || ratings.isEmpty()) return ResponseEntity.badRequest().build();

        for (var r : ratings) {
            Object rawPlayerId = r.get("playerId") != null ? r.get("playerId") : r.get("userId");
            Object rawStars = r.get("stars") != null ? r.get("stars") : r.get("rating");
            if (rawPlayerId == null || rawStars == null) return ResponseEntity.badRequest().build();

            long playerId = Long.parseLong(rawPlayerId.toString());
            int stars = Integer.parseInt(rawStars.toString());
            if (stars < 1 || stars > 5) return ResponseEntity.badRequest().build();

            String reaction = r.get("reaction") != null ? r.get("reaction").toString() : null;
            boolean isMom = Boolean.parseBoolean(String.valueOf(r.getOrDefault("isManOfMatch", false)));

            em.createNativeQuery(
                "INSERT INTO match_player_rating (match_id, rater_id, rated_player_id, stars, reaction, is_man_of_match, created_at) " +
                "VALUES (:m, :rater, :rated, :stars, :reaction, :mom, NOW()) ON CONFLICT DO NOTHING")
                .setParameter("m", matchId)
                .setParameter("rater", user.getId())
                .setParameter("rated", playerId)
                .setParameter("stars", stars)
                .setParameter("reaction", reaction)
                .setParameter("mom", isMom)
                .executeUpdate();
        }
        return ResponseEntity.ok().build();
    }
}

// ── Player Profile Controller ────────────────────────────────
@Slf4j
@RestController
@RequestMapping("/api/sports/players")
@RequiredArgsConstructor
class PlayerProfileController {
    @PersistenceContext private final EntityManager em;
    private final LoggedInUserService loggedInUserService;

    @GetMapping("/me")
    public ResponseEntity<Map<String, Object>> getMyProfile(@AuthenticationPrincipal UserPrincipal principal) {
        return getProfile(loggedInUserService.resolve(principal).getId(), principal);
    }

    @GetMapping("/{userId}")
    public ResponseEntity<Map<String, Object>> getProfile(@PathVariable Long userId,
            @AuthenticationPrincipal UserPrincipal principal) {
        @SuppressWarnings("unchecked")
        List<Object[]> users = em.createNativeQuery(
            "SELECT full_name, flat_no FROM app_user WHERE id = :id LIMIT 1")
            .setParameter("id", userId)
            .getResultList();
        if (users.isEmpty()) return ResponseEntity.notFound().build();

        @SuppressWarnings("unchecked")
        List<Object[]> stats = em.createNativeQuery(
            "SELECT sport, matches_played, wins, losses, draws, tournaments, trophies, total_runs, total_wickets, goals " +
            "FROM player_sport_stat WHERE user_id = :id")
            .setParameter("id", userId)
            .getResultList();

        @SuppressWarnings("unchecked")
        List<Object[]> badges = em.createNativeQuery(
            "SELECT badge_id, earned_at FROM player_badge WHERE user_id = :id ORDER BY earned_at DESC")
            .setParameter("id", userId)
            .getResultList();

        Object[] ratingAgg = (Object[]) em.createNativeQuery(
            "SELECT AVG(stars), COUNT(*) FROM match_player_rating WHERE rated_player_id = :id")
            .setParameter("id", userId)
            .getSingleResult();

        Double avgRating = ratingAgg[0] instanceof Number n ? n.doubleValue() : 0.0;
        Long ratingCount = ratingAgg[1] instanceof Number n ? n.longValue() : 0L;

        Object[] uRow = users.get(0);
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("userId", userId);
        body.put("name", uRow[0] != null ? uRow[0].toString() : "Player");
        body.put("flatNo", uRow[1] != null ? uRow[1].toString() : "");
        body.put("sportStats", stats.stream().map(this::toStatDto).collect(Collectors.toList()));
        body.put("badges", badges.stream().map(this::toBadgeDto).collect(Collectors.toList()));
        body.put("communityRating", avgRating);
        body.put("ratingCount", ratingCount);
        body.put("totalMatches", stats.stream().mapToInt(s -> s[1] instanceof Number n ? n.intValue() : 0).sum());
        body.put("totalTrophies", stats.stream().mapToInt(s -> s[6] instanceof Number n ? n.intValue() : 0).sum());
        body.put("recentMatches", List.of());
        return ResponseEntity.ok(body);
    }

    @GetMapping("/{userId}/badges")
    public ResponseEntity<List<Map<String, Object>>> getBadges(@PathVariable Long userId) {
        @SuppressWarnings("unchecked")
        List<Object[]> badges = em.createNativeQuery(
            "SELECT badge_id, earned_at FROM player_badge WHERE user_id = :id ORDER BY earned_at DESC")
            .setParameter("id", userId)
            .getResultList();
        return ResponseEntity.ok(badges.stream().map(this::toBadgeDto).collect(Collectors.toList()));
    }

    private Map<String, Object> toStatDto(Object[] s) {
        return Map.ofEntries(
            Map.entry("sport", s[0]),
            Map.entry("matchesPlayed", toInt(s[1])),
            Map.entry("wins", toInt(s[2])),
            Map.entry("losses", toInt(s[3])),
            Map.entry("draws", toInt(s[4])),
            Map.entry("winRate", safeDiv(s[2], s[1])),
            Map.entry("tournaments", toInt(s[5])),
            Map.entry("trophies", toInt(s[6])),
            Map.entry("totalRuns", toInt(s[7])),
            Map.entry("totalWickets", toInt(s[8])),
            Map.entry("goals", toInt(s[9]))
        );
    }

    private Map<String, Object> toBadgeDto(Object[] b) {
        return Map.of("id", b[0], "earnedAt", b[1], "isEarned", true);
    }

    private static int toInt(Object o) {
        return o instanceof Number n ? n.intValue() : 0;
    }

    private double safeDiv(Object wins, Object played) {
        try {
            return played != null && ((Number) played).doubleValue() > 0
                ? ((Number) wins).doubleValue() / ((Number) played).doubleValue() : 0.0;
        } catch (Exception e) {
            return 0.0;
        }
    }
}

// ── Leaderboard Controller ───────────────────────────────────
@Slf4j
@RestController
@RequestMapping("/api/sports/leaderboard")
@RequiredArgsConstructor
class SportsLeaderboardMobileController {
    @PersistenceContext private final EntityManager em;
    private final LoggedInUserService loggedInUserService;

    @GetMapping
    public ResponseEntity<List<Map<String, Object>>> getLeaderboard(
            @AuthenticationPrincipal UserPrincipal principal,
            @RequestParam(required = false) String sport,
            @RequestParam(defaultValue = "WINS") String category,
            @RequestParam(defaultValue = "ALL_TIME") String period) {

        AppUser user = loggedInUserService.resolve(principal);
        Long cid = user.getCommunity() != null ? user.getCommunity().getId() : null;
        Long currentUserId = user.getId();

        String valueCol = switch (category) {
            case "RUNS" -> "s.total_runs";
            case "WICKETS" -> "s.total_wickets";
            case "GOALS" -> "s.goals";
            case "MATCHES_PLAYED" -> "s.matches_played";
            case "TROPHIES" -> "s.trophies";
            default -> "s.wins";
        };

        StringBuilder q = new StringBuilder(
            "SELECT u.id, COALESCE(u.full_name, 'Athlete'), COALESCE(u.flat_no, ''), " + valueCol + " AS metric_val " +
            "FROM player_sport_stat s " +
            "JOIN app_user u ON u.id = s.user_id " +
            "WHERE u.community_id = :cid ");
        if (sport != null && !sport.isBlank()) {
            q.append("AND s.sport = :sport ");
        }
        q.append("ORDER BY ").append(valueCol).append(" DESC LIMIT 50");

        var query = em.createNativeQuery(q.toString()).setParameter("cid", cid);
        if (sport != null && !sport.isBlank()) {
            query.setParameter("sport", sport);
        }

        @SuppressWarnings("unchecked")
        List<Object[]> stats = query.getResultList();

        List<Map<String, Object>> result = new ArrayList<>();
        for (int i = 0; i < stats.size(); i++) {
            Object[] row = stats.get(i);
            Long uid = ((Number) row[0]).longValue();
            long v = row[3] instanceof Number n ? n.longValue() : 0L;
            String display = v + " " + category.toLowerCase().replace("_", " ");

            result.add(Map.of(
                "rank", i + 1,
                "userId", uid,
                "name", row[1] != null ? row[1].toString() : "Athlete",
                "flatNo", row[2] != null ? row[2].toString() : "",
                "value", v,
                "displayValue", display,
                "isCurrentUser", uid.equals(currentUserId)
            ));
        }
        return ResponseEntity.ok(result);
    }
}

// ── Badge Controller ─────────────────────────────────────────
@RestController
@RequestMapping("/api/sports/badges")
@RequiredArgsConstructor
class SportsBadgeController {

    /** Returns the full badge catalogue with definitions. */
    @GetMapping
    public ResponseEntity<List<Map<String, Object>>> getAllBadges() {
        return ResponseEntity.ok(BADGE_CATALOGUE);
    }

    private static final List<Map<String, Object>> BADGE_CATALOGUE = List.of(
        badge("tournament_winner",  "Tournament Champion", "🏆", "Won a tournament",         "achievement", "legendary"),
        badge("runner_up",          "Runner-up",           "🥈", "Finished 2nd in tournament","achievement", "epic"),
        badge("century_club",       "Century Club",        "💯", "Scored 100+ runs in a match","achievement", "epic"),
        badge("hat_trick",          "Hat-trick Hero",      "🎩", "Took 3+ wickets in 3 balls","achievement", "legendary"),
        badge("five_wickets",       "Fifer",               "🌟", "Took 5 wickets in an innings","achievement", "rare"),
        badge("top_scorer",         "Top Scorer",          "🏅", "Highest scorer in a tournament","achievement","rare"),
        badge("most_valuable",      "MVP",                 "⭐", "Man of the Match 3+ times", "achievement", "epic"),
        badge("10_matches",         "Veteran",             "💪", "Played 10 matches",         "milestone",   "common"),
        badge("50_matches",         "Legend",              "🦁", "Played 50 matches",         "milestone",   "rare"),
        badge("first_match",        "Debut",               "🌱", "Played your first match",   "participation","common"),
        badge("team_player",        "Team Player",         "🤝", "Rated 'Team Player' 5+ times","milestone", "common"),
        badge("good_sport",         "Good Sport",          "🏅", "Rated 'Good Sport' by peers","participation","common")
    );

    private static Map<String, Object> badge(String id, String name, String emoji, String desc, String cat, String rarity) {
        return Map.of("id",id,"name",name,"emoji",emoji,"description",desc,
            "category",cat,"rarity",rarity,"isEarned",false);
    }
}

// ── Cricket Career Stats Controller ──────────────────────────
@Slf4j
@RestController
@RequestMapping("/api/sports/players")
@RequiredArgsConstructor
class CricketCareerStatsController {

    @PersistenceContext private final EntityManager em;

    /**
     * GET /api/sports/players/{userId}/cricket-stats
     *
     * Aggregates batting and bowling career statistics for a player across all
     * completed innings stored in SportsBattingPerformance / SportsBowlingPerformance.
     * Uses JPQL scalar projections to avoid lazy-loading the full entity graph.
     */
    @GetMapping("/{userId}/cricket-stats")
    @PreAuthorize("isAuthenticated()")
    @Transactional(readOnly = true)
    public ResponseEntity<CricketCareerStatsResponse> getCricketStats(@PathVariable Long userId) {
        log.info("Fetching cricket career stats for userId={}", userId);

        // Resolve player name from AppUser
        @SuppressWarnings("unchecked")
        List<String> names = em.createQuery(
                "SELECT u.fullName FROM AppUser u WHERE u.id = :id")
                .setParameter("id", userId).getResultList();
        if (names.isEmpty()) return ResponseEntity.notFound().build();
        String playerName = names.get(0);

        CricketCareerStatsResponse.BattingStats batting = aggregateBatting(userId);
        CricketCareerStatsResponse.BowlingStats bowling = aggregateBowling(userId);

        return ResponseEntity.ok(new CricketCareerStatsResponse(userId, playerName, batting, bowling));
    }

    @SuppressWarnings("unchecked")
    private CricketCareerStatsResponse.BattingStats aggregateBatting(Long userId) {
        // Scalar projection: runsScored, ballsFaced, fours, sixes, dismissalType(null=notOut), matchId
        List<Object[]> rows = em.createQuery(
                "SELECT b.runsScored, b.ballsFaced, b.fours, b.sixes, b.dismissalType, " +
                "b.innings.matchResult.match.id " +
                "FROM SportsBattingPerformance b WHERE b.player.user.id = :userId")
                .setParameter("userId", userId).getResultList();

        if (rows.isEmpty()) {
            return new CricketCareerStatsResponse.BattingStats(0, 0, 0, 0, "-", 0.0, 0.0, 0, 0, 0, 0);
        }

        int innings    = rows.size();
        int notOuts    = (int) rows.stream().filter(r -> r[4] == null).count();
        int runs       = rows.stream().mapToInt(r -> toInt(r[0])).sum();
        int ballsFaced = rows.stream().mapToInt(r -> toInt(r[1])).sum();
        int fours      = rows.stream().mapToInt(r -> toInt(r[2])).sum();
        int sixes      = rows.stream().mapToInt(r -> toInt(r[3])).sum();
        int centuries  = (int) rows.stream().filter(r -> toInt(r[0]) >= 100).count();
        int fifties    = (int) rows.stream().filter(r -> toInt(r[0]) >= 50 && toInt(r[0]) < 100).count();
        long matches   = rows.stream().map(r -> r[5]).filter(Objects::nonNull).distinct().count();

        int maxRuns    = rows.stream().mapToInt(r -> toInt(r[0])).max().orElse(0);
        boolean maxWasNotOut = rows.stream()
                .filter(r -> toInt(r[0]) == maxRuns)
                .anyMatch(r -> r[4] == null);
        String highScore = maxRuns + (maxWasNotOut ? "*" : "");

        int dismissals = innings - notOuts;
        double avg = dismissals > 0 ? round2((double) runs / dismissals) : (runs > 0 ? 999.0 : 0.0);
        double sr  = ballsFaced > 0 ? round2(runs * 100.0 / ballsFaced) : 0.0;

        return new CricketCareerStatsResponse.BattingStats(
                (int) matches, innings, notOuts, runs, highScore, avg, sr, centuries, fifties, fours, sixes);
    }

    @SuppressWarnings("unchecked")
    private CricketCareerStatsResponse.BowlingStats aggregateBowling(Long userId) {
        // Scalar projection: oversBowled(BigDecimal), runsConceded, wicketsTaken, matchId
        List<Object[]> rows = em.createQuery(
                "SELECT b.oversBowled, b.runsConceded, b.wicketsTaken, " +
                "b.innings.matchResult.match.id " +
                "FROM SportsBowlingPerformance b WHERE b.player.user.id = :userId")
                .setParameter("userId", userId).getResultList();

        if (rows.isEmpty()) {
            return new CricketCareerStatsResponse.BowlingStats(0, 0, 0, 0, "0.0", null, 0.0, null, 0, "-");
        }

        int bowlingInnings = rows.size();
        int wickets        = rows.stream().mapToInt(r -> toInt(r[2])).sum();
        int runsConceded   = rows.stream().mapToInt(r -> toInt(r[1])).sum();
        int fiveWickets    = (int) rows.stream().filter(r -> toInt(r[2]) >= 5).count();
        long matches       = rows.stream().map(r -> r[3]).filter(Objects::nonNull).distinct().count();

        int totalBalls = rows.stream().mapToInt(r -> oversToLegalBalls((BigDecimal) r[0])).sum();
        String oversFormatted = formatOvers(totalBalls);

        Double average    = wickets > 0 ? round2((double) runsConceded / wickets) : null;
        double economy    = totalBalls > 0 ? round2(runsConceded * 6.0 / totalBalls) : 0.0;
        Double strikeRate = wickets > 0 ? round2((double) totalBalls / wickets) : null;

        // Best bowling: highest wickets, then fewest runs
        String bestBowling = rows.stream()
                .filter(r -> toInt(r[2]) > 0)
                .max(Comparator.comparingInt((Object[] r) -> toInt(r[2]))
                        .thenComparingInt(r -> -toInt(r[1])))
                .map(r -> toInt(r[2]) + "/" + toInt(r[1]))
                .orElse("-");

        return new CricketCareerStatsResponse.BowlingStats(
                (int) matches, bowlingInnings, wickets, runsConceded,
                oversFormatted, average, economy, strikeRate, fiveWickets, bestBowling);
    }

    /** Converts a BigDecimal overs field (e.g. 4.3 = 4 overs 3 balls) to total legal balls. */
    private static int oversToLegalBalls(BigDecimal ov) {
        if (ov == null) return 0;
        int fullOvers = ov.intValue();
        // Extract the fractional digit: 4.3 → 3
        int balls = ov.subtract(BigDecimal.valueOf(fullOvers))
                      .multiply(BigDecimal.TEN).abs().intValue();
        return fullOvers * 6 + balls;
    }

    private static String formatOvers(int totalBalls) {
        return (totalBalls / 6) + "." + (totalBalls % 6);
    }

    private static int toInt(Object o) {
        if (o == null) return 0;
        if (o instanceof Number n) return n.intValue();
        return 0;
    }

    private static double round2(double v) {
        return Math.round(v * 100.0) / 100.0;
    }
}
