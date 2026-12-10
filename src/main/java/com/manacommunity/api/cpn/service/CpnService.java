package com.manacommunity.api.cpn.service;

import com.manacommunity.api.cpn.entity.CpnJobReferral;
import com.manacommunity.api.cpn.entity.CpnMemberProfile;
import com.manacommunity.api.cpn.entity.CpnMentorshipBooking;
import com.manacommunity.api.cpn.repository.CpnJobReferralRepository;
import com.manacommunity.api.cpn.repository.CpnMemberProfileRepository;
import com.manacommunity.api.cpn.repository.CpnMentorshipBookingRepository;
import com.manacommunity.api.exception.ResourceNotFoundException;
import com.manacommunity.api.identity.portability.entity.ResidentReputationScore;
import com.manacommunity.api.identity.portability.repository.ResidentReputationScoreRepository;
import com.manacommunity.api.identity.portability.service.ResidentPortabilityService;
import com.manacommunity.api.user.model.AppUser;
import lombok.RequiredArgsConstructor;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.*;

@Service
@RequiredArgsConstructor
public class CpnService {

    private static final List<String> CPN_FEDERATION_TYPES = List.of("IDENTITY_SHARE", "FULL");
    private static final Set<String> VALID_BOOKING_STATUSES = Set.of("ACCEPTED", "COMPLETED", "DECLINED", "CANCELLED");

    private final CpnMemberProfileRepository memberProfileRepository;
    private final CpnJobReferralRepository jobReferralRepository;
    private final CpnMentorshipBookingRepository bookingRepository;
    private final ResidentPortabilityService portabilityService;
    private final ResidentReputationScoreRepository reputationScoreRepository;

    public record UpsertProfileRequest(
            String headline,
            String company,
            String roleTitle,
            String domain,
            String skills,
            Integer yearsExperience,
            Boolean mentorshipAvailable,
            Boolean openToReferrals,
            Boolean isAlumni,
            Long alumniOfCommunityId
    ) {}

    public record CreateJobRequest(
            String title,
            String company,
            String location,
            String jobType,
            String domain,
            String description,
            String applyUrl
    ) {}

    public record BookMentorRequest(
            String topic,
            String preferredSlot,
            String notes
    ) {}

    public record AiCoachInsight(
            Long userId,
            BigDecimal reputationScore,
            int verifiedTenureMonths,
            long openReferralsInNetwork,
            long matchingMentorsInNetwork,
            List<String> recommendations,
            String summary
    ) {}

    public Set<Long> resolveVisibleCommunities(Long callerCommunityId, Long requestedCommunityId) {
        if (callerCommunityId == null) {
            throw new IllegalArgumentException("Caller community context is required");
        }
        Set<Long> visible = new LinkedHashSet<>();
        visible.add(callerCommunityId);
        visible.addAll(portabilityService.getActiveFederatedPartnerIds(callerCommunityId, CPN_FEDERATION_TYPES));

        if (requestedCommunityId != null) {
            if (!visible.contains(requestedCommunityId)) {
                throw new AccessDeniedException(
                        "Community " + requestedCommunityId + " does not have an active identity federation link");
            }
            return Set.of(requestedCommunityId);
        }
        return visible;
    }

    @Transactional(readOnly = true)
    public List<CpnMemberProfile> getDirectory(
            Long callerCommunityId,
            Long requestedCommunityId,
            String domain,
            Boolean alumniOnly) {
        Set<Long> communities = resolveVisibleCommunities(callerCommunityId, requestedCommunityId);
        List<CpnMemberProfile> profiles = memberProfileRepository.findVisibleProfiles(communities);
        String domainFilter = domain != null ? domain.trim().toLowerCase(Locale.ROOT) : "";
        boolean onlyAlumni = Boolean.TRUE.equals(alumniOnly);

        return profiles.stream()
                .filter(p -> !onlyAlumni || Boolean.TRUE.equals(p.getIsAlumni()))
                .filter(p -> domainFilter.isEmpty() || matchesDomain(p.getDomain(), p.getSkills(), domainFilter))
                .toList();
    }

    @Transactional(readOnly = true)
    public CpnMemberProfile getMyProfile(AppUser user, Long callerCommunityId) {
        return memberProfileRepository.findByUserId(user.getId())
                .orElseGet(() -> {
                    Optional<ResidentReputationScore> scoreOpt =
                            reputationScoreRepository.findByResidentIdAndCommunityId(user.getId(), callerCommunityId);
                    return CpnMemberProfile.builder()
                            .userId(user.getId())
                            .communityId(callerCommunityId)
                            .fullName(user.getFullName() != null ? user.getFullName() : user.getUsername())
                            .flatLabel(user.getFlatNo())
                            .reputationScore(scoreOpt.map(ResidentReputationScore::getScore)
                                    .orElse(BigDecimal.valueOf(50.00)))
                            .verifiedTenureMonths(scoreOpt.map(ResidentReputationScore::getTenureMonths).orElse(0))
                            .build();
                });
    }

    @Transactional
    public CpnMemberProfile upsertMyProfile(AppUser user, Long callerCommunityId, UpsertProfileRequest req) {
        Set<Long> visibleCommunities = resolveVisibleCommunities(callerCommunityId, null);
        if (req.alumniOfCommunityId() != null && !visibleCommunities.contains(req.alumniOfCommunityId())) {
            throw new AccessDeniedException("Alumni community is not federated with your current community");
        }

        Optional<ResidentReputationScore> scoreOpt =
                reputationScoreRepository.findByResidentIdAndCommunityId(user.getId(), callerCommunityId);

        CpnMemberProfile profile = memberProfileRepository.findByUserId(user.getId())
                .orElseGet(() -> CpnMemberProfile.builder()
                        .userId(user.getId())
                        .communityId(callerCommunityId)
                        .build());

        profile.setCommunityId(callerCommunityId);
        profile.setFullName(user.getFullName() != null ? user.getFullName() : user.getUsername());
        profile.setFlatLabel(user.getFlatNo());
        profile.setHeadline(trimOrNull(req.headline()));
        profile.setCompany(trimOrNull(req.company()));
        profile.setRoleTitle(trimOrNull(req.roleTitle()));
        profile.setDomain(trimOrNull(req.domain()));
        profile.setSkills(trimOrNull(req.skills()));
        profile.setYearsExperience(req.yearsExperience() != null ? Math.max(0, req.yearsExperience()) : 0);
        profile.setMentorshipAvailable(Boolean.TRUE.equals(req.mentorshipAvailable()));
        profile.setOpenToReferrals(Boolean.TRUE.equals(req.openToReferrals()));
        profile.setIsAlumni(Boolean.TRUE.equals(req.isAlumni()));
        profile.setAlumniOfCommunityId(req.alumniOfCommunityId());
        profile.setActive(true);
        profile.setUpdatedAt(Instant.now());

        scoreOpt.ifPresent(rep -> {
            if (rep.getScore() != null) {
                profile.setReputationScore(rep.getScore());
            }
            if (rep.getTenureMonths() != null) {
                profile.setVerifiedTenureMonths(rep.getTenureMonths());
            }
        });

        return memberProfileRepository.save(profile);
    }

    @Transactional(readOnly = true)
    public List<CpnJobReferral> getJobs(Long callerCommunityId, Long requestedCommunityId, String domain) {
        Set<Long> communities = resolveVisibleCommunities(callerCommunityId, requestedCommunityId);
        List<CpnJobReferral> jobs = jobReferralRepository.findByCommunityIdInAndActiveTrueOrderByCreatedAtDesc(communities);
        String domainFilter = domain != null ? domain.trim().toLowerCase(Locale.ROOT) : "";
        if (domainFilter.isEmpty()) {
            return jobs;
        }
        return jobs.stream()
                .filter(j -> matchesDomain(j.getDomain(), j.getTitle() + " " + Objects.toString(j.getDescription(), ""), domainFilter))
                .toList();
    }

    @Transactional
    public CpnJobReferral createJob(AppUser user, Long callerCommunityId, CreateJobRequest req) {
        if (req.title() == null || req.title().isBlank() || req.company() == null || req.company().isBlank()) {
            throw new IllegalArgumentException("Job title and company are required");
        }
        CpnJobReferral job = CpnJobReferral.builder()
                .communityId(callerCommunityId)
                .postedByUserId(user.getId())
                .postedByName(user.getFullName() != null ? user.getFullName() : user.getUsername())
                .title(req.title().trim())
                .company(req.company().trim())
                .location(trimOrNull(req.location()))
                .jobType(req.jobType() != null && !req.jobType().isBlank()
                        ? req.jobType().trim().toUpperCase(Locale.ROOT) : "FULL_TIME")
                .domain(trimOrNull(req.domain()))
                .description(trimOrNull(req.description()))
                .applyUrl(trimOrNull(req.applyUrl()))
                .referralCount(0)
                .active(true)
                .build();
        return jobReferralRepository.save(job);
    }

    @Transactional
    public CpnJobReferral referJob(Long callerCommunityId, Long jobId) {
        Set<Long> visible = resolveVisibleCommunities(callerCommunityId, null);
        CpnJobReferral job = jobReferralRepository.findById(jobId)
                .orElseThrow(() -> new ResourceNotFoundException("Job referral not found: " + jobId));
        if (!visible.contains(job.getCommunityId())) {
            throw new AccessDeniedException("Job referral belongs to a non-federated community");
        }
        if (!Boolean.TRUE.equals(job.getActive())) {
            throw new IllegalStateException("Job referral is no longer active");
        }
        job.setReferralCount((job.getReferralCount() != null ? job.getReferralCount() : 0) + 1);
        return jobReferralRepository.save(job);
    }

    @Transactional(readOnly = true)
    public List<CpnMemberProfile> getMentors(Long callerCommunityId, Long requestedCommunityId, String domain) {
        Set<Long> communities = resolveVisibleCommunities(callerCommunityId, requestedCommunityId);
        List<CpnMemberProfile> mentors = memberProfileRepository.findAvailableMentors(communities);
        String domainFilter = domain != null ? domain.trim().toLowerCase(Locale.ROOT) : "";
        if (domainFilter.isEmpty()) {
            return mentors;
        }
        return mentors.stream()
                .filter(m -> matchesDomain(m.getDomain(), m.getSkills(), domainFilter))
                .toList();
    }

    @Transactional
    public CpnMentorshipBooking bookMentor(
            AppUser mentee,
            Long callerCommunityId,
            Long mentorIdOrProfileId,
            BookMentorRequest req) {
        if (req.topic() == null || req.topic().isBlank()) {
            throw new IllegalArgumentException("Mentorship topic is required");
        }
        Set<Long> visible = resolveVisibleCommunities(callerCommunityId, null);

        CpnMemberProfile mentor = memberProfileRepository.findById(mentorIdOrProfileId)
                .or(() -> memberProfileRepository.findByUserId(mentorIdOrProfileId))
                .orElseThrow(() -> new ResourceNotFoundException("Mentor profile not found: " + mentorIdOrProfileId));

        boolean isVisible = visible.contains(mentor.getCommunityId())
                || (mentor.getAlumniOfCommunityId() != null && visible.contains(mentor.getAlumniOfCommunityId()));
        if (!isVisible) {
            throw new AccessDeniedException("Mentor is outside your federated community network");
        }
        if (!Boolean.TRUE.equals(mentor.getActive()) || !Boolean.TRUE.equals(mentor.getMentorshipAvailable())) {
            throw new IllegalStateException("This resident is not currently accepting mentorship sessions");
        }
        if (Objects.equals(mentor.getUserId(), mentee.getId())) {
            throw new IllegalArgumentException("You cannot book a mentorship session with yourself");
        }

        CpnMentorshipBooking booking = CpnMentorshipBooking.builder()
                .mentorProfileId(mentor.getId())
                .mentorUserId(mentor.getUserId())
                .menteeUserId(mentee.getId())
                .communityId(callerCommunityId)
                .topic(req.topic().trim())
                .preferredSlot(trimOrNull(req.preferredSlot()))
                .notes(trimOrNull(req.notes()))
                .status("REQUESTED")
                .build();
        return bookingRepository.save(booking);
    }

    @Transactional(readOnly = true)
    public List<CpnMentorshipBooking> getMyMentorships(Long userId) {
        return bookingRepository.findByMenteeUserIdOrMentorUserIdOrderByCreatedAtDesc(userId, userId);
    }

    @Transactional
    public CpnMentorshipBooking updateMentorshipStatus(Long callerUserId, Long bookingId, String status) {
        String normalized = status != null ? status.trim().toUpperCase(Locale.ROOT) : "";
        if (!VALID_BOOKING_STATUSES.contains(normalized)) {
            throw new IllegalArgumentException("Invalid booking status: " + status);
        }
        CpnMentorshipBooking booking = bookingRepository.findById(bookingId)
                .orElseThrow(() -> new ResourceNotFoundException("Mentorship booking not found: " + bookingId));

        boolean isMentor = Objects.equals(booking.getMentorUserId(), callerUserId);
        boolean isMentee = Objects.equals(booking.getMenteeUserId(), callerUserId);
        if (!isMentor && !isMentee) {
            throw new AccessDeniedException("You are not a participant in this mentorship booking");
        }
        if (("ACCEPTED".equals(normalized) || "DECLINED".equals(normalized)) && !isMentor) {
            throw new AccessDeniedException("Only the mentor can accept or decline a mentorship request");
        }
        booking.setStatus(normalized);
        booking.setUpdatedAt(Instant.now());
        return bookingRepository.save(booking);
    }

    @Transactional(readOnly = true)
    public AiCoachInsight buildAiCoachInsights(Long callerUserId, Long callerCommunityId, Long targetUserId) {
        Long effectiveUserId = targetUserId != null ? targetUserId : callerUserId;
        Set<Long> visible = resolveVisibleCommunities(callerCommunityId, null);

        Optional<CpnMemberProfile> profileOpt = memberProfileRepository.findByUserId(effectiveUserId);
        if (!Objects.equals(effectiveUserId, callerUserId)) {
            CpnMemberProfile targetProfile = profileOpt.orElseThrow(
                    () -> new AccessDeniedException("Cannot inspect another user's coaching insights without a shared profile"));
            boolean shared = visible.contains(targetProfile.getCommunityId())
                    || (targetProfile.getAlumniOfCommunityId() != null
                        && visible.contains(targetProfile.getAlumniOfCommunityId()));
            if (!shared) {
                throw new AccessDeniedException("User is outside your federated community network");
            }
        }

        ResidentReputationScore rep = reputationScoreRepository
                .findByResidentIdAndCommunityId(effectiveUserId, callerCommunityId)
                .orElse(null);
        BigDecimal score = rep != null && rep.getScore() != null
                ? rep.getScore()
                : profileOpt.map(CpnMemberProfile::getReputationScore).orElse(BigDecimal.valueOf(50.00));
        int tenure = rep != null && rep.getTenureMonths() != null
                ? rep.getTenureMonths()
                : profileOpt.map(CpnMemberProfile::getVerifiedTenureMonths).orElse(0);

        List<CpnJobReferral> networkJobs =
                jobReferralRepository.findByCommunityIdInAndActiveTrueOrderByCreatedAtDesc(visible);
        List<CpnMemberProfile> mentors = memberProfileRepository.findAvailableMentors(visible);

        String userDomain = profileOpt.map(CpnMemberProfile::getDomain).orElse(null);
        long matchingMentors = mentors.stream()
                .filter(m -> !Objects.equals(m.getUserId(), effectiveUserId))
                .filter(m -> userDomain == null || userDomain.isBlank()
                        || matchesDomain(m.getDomain(), m.getSkills(), userDomain.toLowerCase(Locale.ROOT)))
                .count();

        List<String> recommendations = new ArrayList<>();
        if (profileOpt.isEmpty()) {
            recommendations.add("Publish your verified resident/alumni CPN profile so neighbors and federated peers can discover your expertise.");
        } else {
            CpnMemberProfile p = profileOpt.get();
            if (!Boolean.TRUE.equals(p.getOpenToReferrals())) {
                recommendations.add("Enable 'Open to Referrals' in your CPN profile to collaborate with " + networkJobs.size() + " active community listings.");
            }
            if (!Boolean.TRUE.equals(p.getMentorshipAvailable()) && p.getYearsExperience() >= 5) {
                recommendations.add("With " + p.getYearsExperience() + "+ years of experience, opt into Mentorship to guide junior residents and alumni.");
            }
            if (Boolean.TRUE.equals(p.getIsAlumni())) {
                recommendations.add("Leverage your Alumni badge across federated communities to expand cross-township referrals.");
            }
        }
        if (matchingMentors > 0) {
            recommendations.add("Connect with " + matchingMentors + " verified mentors available across your community & federated network.");
        }
        if (networkJobs.size() > 0) {
            recommendations.add("Explore " + networkJobs.size() + " open job referrals posted by verified residents and alumni.");
        }
        if (recommendations.isEmpty()) {
            recommendations.add("Maintain timely dues & community participation to raise your portable trust score (" + score + "/100).");
        }

        String summary = String.format(
                "Trust Score %s/100 (%d mo tenure) | %d network jobs & %d mentors reachable across %d federated community scope(s).",
                score.toPlainString(), tenure, networkJobs.size(), matchingMentors, visible.size());

        return new AiCoachInsight(
                effectiveUserId,
                score,
                tenure,
                networkJobs.size(),
                matchingMentors,
                recommendations,
                summary
        );
    }

    private static boolean matchesDomain(String domain, String secondaryText, String filterLower) {
        if (domain != null && domain.toLowerCase(Locale.ROOT).contains(filterLower)) {
            return true;
        }
        return secondaryText != null && secondaryText.toLowerCase(Locale.ROOT).contains(filterLower);
    }

    private static String trimOrNull(String value) {
        if (value == null) return null;
        String trimmed = value.trim();
        return trimmed.isEmpty() ? null : trimmed;
    }
}
