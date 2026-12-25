package com.manacommunity.api.wellness.service;

import com.manacommunity.api.exception.ResourceNotFoundException;
import com.manacommunity.api.wellness.dto.ChallengeParticipantDto;
import com.manacommunity.api.wellness.dto.WellnessChallengeDto;
import com.manacommunity.api.wellness.dto.WellnessProviderDto;
import com.manacommunity.api.wellness.entity.ChallengeParticipant;
import com.manacommunity.api.wellness.entity.WellnessChallenge;
import com.manacommunity.api.wellness.entity.WellnessProvider;
import com.manacommunity.api.wellness.enums.WellnessEnums.ChallengeStatus;
import com.manacommunity.api.wellness.enums.WellnessEnums.WellnessProviderType;
import com.manacommunity.api.wellness.repository.ChallengeParticipantRepository;
import com.manacommunity.api.wellness.repository.WellnessChallengeRepository;
import com.manacommunity.api.wellness.repository.WellnessProviderRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.stream.Collectors;

/** A society's wellness challenges, and the dietitians and trainers its admins have added. */
@Service
@RequiredArgsConstructor
public class WellnessCommunityService {

    private final WellnessChallengeRepository challenges;
    private final ChallengeParticipantRepository participants;
    private final WellnessProviderRepository providers;

    // ── Challenges ──

    @Transactional(readOnly = true)
    public List<WellnessChallengeDto> challenges(Long userId, Long communityId, ChallengeStatus status) {
        List<WellnessChallenge> visible = challenges.findVisibleTo(communityId).stream()
                .filter(c -> status == null ? statusToday(c) != ChallengeStatus.CANCELLED : statusToday(c) == status)
                .toList();
        if (visible.isEmpty()) return List.of();
        Map<Long, List<ChallengeParticipant>> joined = participants
                .findByChallengeIdIn(visible.stream().map(WellnessChallenge::getId).toList()).stream()
                .collect(Collectors.groupingBy(p -> p.getChallenge().getId()));
        return visible.stream().map(c -> toDto(c, joined.getOrDefault(c.getId(), List.of()), userId)).toList();
    }

    @Transactional
    public WellnessChallengeDto create(Long adminId, Long communityId, WellnessChallengeDto dto) {
        requireSociety(communityId);
        String title = text(dto.getTitle(), 255);
        if (title == null) throw new IllegalArgumentException("Give the challenge a name.");
        if (dto.getChallengeType() == null) throw new IllegalArgumentException("Choose the kind of challenge.");
        if (dto.getStartDate() == null || dto.getEndDate() == null) throw new IllegalArgumentException("Choose a start and an end date.");
        if (dto.getEndDate().isBefore(dto.getStartDate())) throw new IllegalArgumentException("The end date must be after the start date.");
        if (dto.getEndDate().isBefore(today())) throw new IllegalArgumentException("The end date has already passed.");
        if (dto.getTargetValue() == null || dto.getTargetValue() < 1) throw new IllegalArgumentException("Set a target of 1 or more.");
        if (dto.getMaxParticipants() != null && dto.getMaxParticipants() < 1) throw new IllegalArgumentException("Allow at least 1 person to join.");
        WellnessChallenge saved = challenges.save(WellnessChallenge.builder()
                .title(title).description(text(dto.getDescription(), 2000))
                .challengeType(dto.getChallengeType()).status(ChallengeStatus.UPCOMING)
                .startDate(dto.getStartDate()).endDate(dto.getEndDate())
                .targetValue(dto.getTargetValue()).targetUnit(text(dto.getTargetUnit(), 50))
                .maxParticipants(dto.getMaxParticipants()).badgeName(text(dto.getBadgeName(), 100))
                .communityId(communityId).createdByUserId(adminId)
                .build());
        return toDto(saved, List.of(), adminId);
    }

    @Transactional
    public void cancel(Long communityId, Long challengeId) {
        WellnessChallenge challenge = challenge(challengeId, communityId);
        requireOwn(challenge.getCommunityId(), communityId, "Challenge", challengeId);
        challenge.setStatus(ChallengeStatus.CANCELLED);
        challenges.save(challenge);
    }

    @Transactional
    public ChallengeParticipantDto join(Long userId, Long communityId, Long challengeId) {
        WellnessChallenge challenge = challenge(challengeId, communityId);
        ChallengeStatus status = statusToday(challenge);
        if (status != ChallengeStatus.ACTIVE && status != ChallengeStatus.UPCOMING) {
            throw new IllegalStateException("This challenge has ended.");
        }
        List<ChallengeParticipant> joined = participants.findByChallengeId(challengeId);
        if (joined.stream().anyMatch(p -> p.getUserId().equals(userId))) {
            throw new IllegalStateException("You have already joined this challenge.");
        }
        if (challenge.getMaxParticipants() != null && joined.size() >= challenge.getMaxParticipants()) {
            throw new IllegalStateException("This challenge is full.");
        }
        return toDto(participants.save(ChallengeParticipant.builder()
                .challenge(challenge).userId(userId).currentProgress(0).joinedDate(today())
                .completed(false).badgeEarned(false).build()));
    }

    @Transactional
    public ChallengeParticipantDto updateProgress(Long userId, Long communityId, Long challengeId, Integer progress) {
        WellnessChallenge challenge = challenge(challengeId, communityId);
        ChallengeParticipant mine = participants.findByChallengeIdAndUserId(challengeId, userId)
                .orElseThrow(() -> new IllegalArgumentException("Join the challenge first."));
        if (statusToday(challenge) != ChallengeStatus.ACTIVE) {
            throw new IllegalStateException("Progress can be added only while the challenge is running.");
        }
        if (progress == null || progress < 0) throw new IllegalArgumentException("Progress can't be less than 0.");
        boolean done = challenge.getTargetValue() != null && progress >= challenge.getTargetValue();
        mine.setCurrentProgress(progress);
        mine.setCompletedDate(!done ? null : mine.getCompletedDate() != null ? mine.getCompletedDate() : today());
        mine.setCompleted(done);
        mine.setBadgeEarned(done);
        return toDto(participants.save(mine));
    }

    // ── Dietitians, trainers and gyms ──

    @Transactional(readOnly = true)
    public List<WellnessProviderDto> providers(Long communityId, WellnessProviderType type) {
        return providers.findByActiveTrue().stream()
                .filter(p -> visible(p.getCommunityId(), communityId) && (type == null || p.getProviderType() == type))
                .map(WellnessCommunityService::toDto).toList();
    }

    /** Ratings and the "verified" mark are never taken from the form: nothing here has checked them. */
    @Transactional
    public WellnessProviderDto addProvider(Long communityId, WellnessProviderDto dto) {
        requireSociety(communityId);
        String name = text(dto.getName(), 255);
        if (name == null) throw new IllegalArgumentException("Enter the person's or gym's name.");
        if (dto.getProviderType() == null) throw new IllegalArgumentException("Choose what they offer.");
        String phone = text(dto.getPhone(), 20);
        if (phone == null) throw new IllegalArgumentException("Enter a phone number so members can reach them.");
        boolean online = Boolean.TRUE.equals(dto.getAvailableOnline());
        boolean inPerson = Boolean.TRUE.equals(dto.getAvailableInPerson());
        if (!online && !inPerson) throw new IllegalArgumentException("Choose online, in person, or both.");
        if (dto.getConsultationFee() != null && (dto.getConsultationFee().signum() < 0
                || dto.getConsultationFee().compareTo(new BigDecimal("1000000")) > 0)) {
            throw new IllegalArgumentException("Enter a valid fee.");
        }
        Integer years = dto.getExperienceYears();
        if (years != null && (years < 0 || years > 80)) throw new IllegalArgumentException("Enter valid years of experience.");
        return toDto(providers.save(WellnessProvider.builder()
                .name(name).providerType(dto.getProviderType()).specialty(text(dto.getSpecialty(), 255))
                .description(text(dto.getDescription(), 2000)).experienceYears(years).totalReviews(0)
                .consultationFee(dto.getConsultationFee()).availableOnline(online).availableInPerson(inPerson)
                .location(text(dto.getLocation(), 500)).phone(phone).email(text(dto.getEmail(), 255))
                .communityId(communityId).verified(false).active(true).build()));
    }

    /** Hides the provider from members. Past bookings are kept. */
    @Transactional
    public void removeProvider(Long communityId, Long providerId) {
        WellnessProvider provider = providers.findById(providerId)
                .orElseThrow(() -> new ResourceNotFoundException("Wellness provider", providerId));
        requireOwn(provider.getCommunityId(), communityId, "Wellness provider", providerId);
        provider.setActive(false);
        providers.save(provider);
    }

    // ── Shared rules ──

    private static LocalDate today() { return LocalDate.now(WellnessPlanService.IST); }

    /** The dates decide the status, as nothing moves a saved challenge from upcoming to active. */
    private static ChallengeStatus statusToday(WellnessChallenge c) {
        if (c.getStatus() == ChallengeStatus.CANCELLED || c.getStatus() == ChallengeStatus.COMPLETED) return c.getStatus();
        LocalDate today = today();
        return today.isBefore(c.getStartDate()) ? ChallengeStatus.UPCOMING
                : today.isAfter(c.getEndDate()) ? ChallengeStatus.COMPLETED : ChallengeStatus.ACTIVE;
    }

    private WellnessChallenge challenge(Long id, Long communityId) {
        return challenges.findById(id).filter(c -> visible(c.getCommunityId(), communityId))
                .orElseThrow(() -> new ResourceNotFoundException("Challenge", id));
    }

    /** Entries without a society are shared with every society. */
    private static boolean visible(Long owner, Long communityId) {
        return owner == null || owner.equals(communityId);
    }

    private static void requireSociety(Long communityId) {
        if (communityId == null) throw new IllegalStateException("Choose a society first.");
    }

    private static void requireOwn(Long owner, Long communityId, String what, Long id) {
        requireSociety(communityId);
        if (!Objects.equals(owner, communityId)) throw new ResourceNotFoundException(what, id);
    }

    private static String text(String value, int max) {
        String t = value == null ? "" : value.trim();
        if (t.length() > max) throw new IllegalArgumentException("Please keep each field under " + max + " characters.");
        return t.isEmpty() ? null : t;
    }

    private static WellnessChallengeDto toDto(WellnessChallenge c, List<ChallengeParticipant> joined, Long userId) {
        ChallengeParticipant mine = joined.stream().filter(p -> p.getUserId().equals(userId)).findFirst().orElse(null);
        return WellnessChallengeDto.builder()
                .id(c.getId()).title(c.getTitle()).description(c.getDescription())
                .challengeType(c.getChallengeType()).status(statusToday(c))
                .startDate(c.getStartDate()).endDate(c.getEndDate())
                .targetValue(c.getTargetValue()).targetUnit(c.getTargetUnit())
                .maxParticipants(c.getMaxParticipants()).communityId(c.getCommunityId())
                .createdByUserId(c.getCreatedByUserId())
                .badgeName(c.getBadgeName()).badgeIcon(c.getBadgeIcon())
                .participantCount(joined.size())
                .joined(mine != null).myProgress(mine == null ? null : mine.getCurrentProgress())
                .build();
    }

    private static ChallengeParticipantDto toDto(ChallengeParticipant p) {
        return ChallengeParticipantDto.builder()
                .id(p.getId()).userId(p.getUserId())
                .currentProgress(p.getCurrentProgress()).joinedDate(p.getJoinedDate())
                .completed(p.getCompleted()).completedDate(p.getCompletedDate()).badgeEarned(p.getBadgeEarned())
                .build();
    }

    private static WellnessProviderDto toDto(WellnessProvider p) {
        return WellnessProviderDto.builder()
                .id(p.getId()).name(p.getName()).providerType(p.getProviderType())
                .specialty(p.getSpecialty()).description(p.getDescription())
                .experienceYears(p.getExperienceYears()).rating(p.getRating()).totalReviews(p.getTotalReviews())
                .consultationFee(p.getConsultationFee())
                .availableOnline(p.getAvailableOnline()).availableInPerson(p.getAvailableInPerson())
                .location(p.getLocation()).phone(p.getPhone()).email(p.getEmail()).photoUrl(p.getPhotoUrl())
                .communityId(p.getCommunityId()).verified(p.getVerified()).active(p.getActive())
                .build();
    }
}
