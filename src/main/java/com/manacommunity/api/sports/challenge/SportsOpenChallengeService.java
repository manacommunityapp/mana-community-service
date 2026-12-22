package com.manacommunity.api.sports.challenge;

import com.manacommunity.api.exception.ResourceNotFoundException;
import com.manacommunity.api.user.model.AppUser;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDateTime;
import java.util.List;
import java.util.Locale;

/** Open challenges between residents of one society: post, list, accept, cancel. */
@Service
@RequiredArgsConstructor
public class SportsOpenChallengeService {

    private final SportsOpenChallengeRepository repo;

    public record CreateRequest(String title, String sport, String format, String venue, String scheduledTime, String notes) {}

    public record ChallengeView(Long id, String title, String sport, Long creatorId, String creatorName, String creatorFlat,
                                String format, String venue, String scheduledTime, String status,
                                String challengerName, String challengerFlat, String notes, LocalDateTime createdAt) {
        static ChallengeView of(SportsOpenChallenge c) {
            return new ChallengeView(c.getId(), c.getTitle(), c.getSport(), c.getCreatorUserId(), c.getCreatorName(),
                    c.getCreatorFlat(), c.getFormat(), c.getVenue(), c.getScheduledTime(), c.getStatus().name(),
                    c.getChallengerName(), c.getChallengerFlat(), c.getNotes(), c.getCreatedAt());
        }
    }

    private static Long society(AppUser user) {
        if (user.getCommunity() == null) throw new IllegalStateException("Join a society to see and post challenges.");
        return user.getCommunity().getId();
    }

    private static String required(String value, int max, String label) {
        String t = value == null ? "" : value.trim();
        if (t.isEmpty()) throw new IllegalArgumentException(label + " is required.");
        if (t.length() > max) throw new IllegalArgumentException(label + " is too long.");
        return t;
    }

    private static String optional(String value, int max, String label) {
        if (value == null || value.isBlank()) return null;
        String t = value.trim();
        if (t.length() > max) throw new IllegalArgumentException(label + " is too long.");
        return t;
    }

    @Transactional(readOnly = true)
    public List<ChallengeView> list(AppUser user, String sport) {
        return repo.findTop100ByCommunityIdAndStatusInOrderByCreatedAtDesc(society(user),
                        List.of(SportsOpenChallenge.Status.OPEN, SportsOpenChallenge.Status.ACCEPTED))
                .stream()
                .filter(c -> sport == null || sport.isBlank() || c.getSport().equalsIgnoreCase(sport))
                .map(ChallengeView::of).toList();
    }

    @Transactional
    public ChallengeView create(AppUser user, CreateRequest req) {
        if (req == null) throw new IllegalArgumentException("Challenge details are required.");
        SportsOpenChallenge c = SportsOpenChallenge.builder()
                .communityId(society(user))
                .sport(required(req.sport(), 30, "Sport").toUpperCase(Locale.ROOT))
                .title(required(req.title(), 150, "Title"))
                .format(required(req.format(), 60, "Format"))
                .venue(optional(req.venue(), 150, "Venue"))
                .scheduledTime(optional(req.scheduledTime(), 60, "Time"))
                .notes(optional(req.notes(), 500, "Notes"))
                .creatorUserId(user.getId())
                .creatorName(user.getFullName())
                .creatorFlat(user.getFlatNo())
                .build();
        return ChallengeView.of(repo.save(c));
    }

    @Transactional
    public ChallengeView accept(AppUser user, Long id) {
        SportsOpenChallenge c = inSociety(user, id);
        if (c.getCreatorUserId().equals(user.getId())) throw new IllegalStateException("You cannot accept your own challenge.");
        if (c.getStatus() != SportsOpenChallenge.Status.OPEN) throw new IllegalStateException("This challenge has already been taken.");
        c.setStatus(SportsOpenChallenge.Status.ACCEPTED);
        c.setChallengerUserId(user.getId());
        c.setChallengerName(user.getFullName());
        c.setChallengerFlat(user.getFlatNo());
        c.setUpdatedAt(LocalDateTime.now());
        return ChallengeView.of(repo.save(c));
    }

    @Transactional
    public ChallengeView cancel(AppUser user, Long id) {
        SportsOpenChallenge c = inSociety(user, id);
        if (!c.getCreatorUserId().equals(user.getId())) throw new IllegalStateException("Only the person who posted it can cancel it.");
        if (c.getStatus() == SportsOpenChallenge.Status.COMPLETED || c.getStatus() == SportsOpenChallenge.Status.CANCELLED) {
            throw new IllegalStateException("This challenge is already closed.");
        }
        c.setStatus(SportsOpenChallenge.Status.CANCELLED);
        c.setUpdatedAt(LocalDateTime.now());
        return ChallengeView.of(repo.save(c));
    }

    private SportsOpenChallenge inSociety(AppUser user, Long id) {
        Long community = society(user);
        return repo.findById(id).filter(c -> community.equals(c.getCommunityId()))
                .orElseThrow(() -> new ResourceNotFoundException("Challenge", id));
    }
}
