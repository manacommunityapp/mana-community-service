package com.manacommunity.api.unit.service;

import com.manacommunity.api.experiences.entity.*;
import com.manacommunity.api.experiences.repository.*;
import com.manacommunity.api.experiences.service.ExperiencesService;
import com.manacommunity.api.experiences.service.ExperiencesService.*;
import com.manacommunity.api.model.Community;
import com.manacommunity.api.user.model.AppUser;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.math.BigDecimal;
import java.util.List;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;

@ExtendWith(MockitoExtension.class)
class ExperiencesServiceTest {

    @Mock private ExperienceRepository experienceRepository;
    @Mock private ExperienceBookingRepository bookingRepository;
    @Mock private ExperienceWaitlistRepository waitlistRepository;
    @Mock private ExperienceRefundRepository refundRepository;
    @Mock private ExperienceReviewRepository reviewRepository;
    @Mock private ExperienceUserInterestRepository userInterestRepository;

    @InjectMocks
    private ExperiencesService experiencesService;

    private AppUser organizer;
    private AppUser resident;
    private ExperienceEntity sampleExp;

    @BeforeEach
    void setUp() {
        Community community = new Community();
        community.setId(1L);

        organizer = new AppUser();
        organizer.setId(10L);
        organizer.setFullName("Priya Wellness");
        organizer.setCommunity(community);

        resident = new AppUser();
        resident.setId(20L);
        resident.setFullName("Arjun Mehta");
        resident.setPhone("9876543210");
        resident.setCommunity(community);

        sampleExp = ExperienceEntity.builder()
            .id("exp-yoga-1")
            .communityId(1L)
            .organizerUserId(10L)
            .title("Morning Yoga")
            .category("WORKSHOPS")
            .isFree(false)
            .priceIndividual(200)
            .capacity(10)
            .registeredCount(2)
            .status("UPCOMING")
            .build();
    }

    @Test
    void testBookExperienceCalculatesDiscountAndUpdatesCapacity() {
        when(experienceRepository.findByIdForUpdate("exp-yoga-1")).thenReturn(Optional.of(sampleExp));
        when(bookingRepository.save(any(ExperienceBookingEntity.class))).thenAnswer(i -> i.getArgument(0));
        when(experienceRepository.save(any(ExperienceEntity.class))).thenAnswer(i -> i.getArgument(0));

        BookResult result = experiencesService.bookExperience(
            resident,
            new BookRequest("exp-yoga-1", "Arjun", "9876543210", 2, "GENERAL", "MANA10", null)
        );

        assertEquals(360.0, result.totalAmount());
        assertEquals(40.0, result.discountAmount());
        assertEquals("CONFIRMED", result.status());
        assertEquals(4, sampleExp.getRegisteredCount());
        verify(bookingRepository, times(1)).save(any(ExperienceBookingEntity.class));
    }

    @Test
    void testBookExperienceRejectsOverCapacity() {
        sampleExp.setCapacity(3);
        sampleExp.setRegisteredCount(2);
        when(experienceRepository.findByIdForUpdate("exp-yoga-1")).thenReturn(Optional.of(sampleExp));

        assertThrows(IllegalStateException.class, () ->
            experiencesService.bookExperience(
                resident,
                new BookRequest("exp-yoga-1", "Arjun", "9876543210", 2, "GENERAL", null, null)
            )
        );
    }

    @Test
    void testOrganizerReportAggregatesRealPersistedBookings() {
        when(experienceRepository.findById("exp-yoga-1")).thenReturn(Optional.of(sampleExp));
        ExperienceBookingEntity b1 = ExperienceBookingEntity.builder()
            .bookingId("EXP-1")
            .experienceId("exp-yoga-1")
            .residentName("Arjun Mehta")
            .ticketType("GENERAL")
            .attendeeCount(2)
            .totalAmount(BigDecimal.valueOf(400.0))
            .status("CONFIRMED")
            .checkedIn(true)
            .refundStatus("NONE")
            .build();
        when(bookingRepository.findByExperienceIdOrderByCreatedAtDesc("exp-yoga-1")).thenReturn(List.of(b1));

        OrganizerReportDto report = experiencesService.getOrganizerReport(organizer, "exp-yoga-1");
        assertEquals(400.0, report.grossRevenue());
        assertEquals(20.0, report.platformFee());
        assertEquals(380.0, report.netSettlement());
        assertEquals(1, report.attendees().size());
        assertEquals(1, report.checkedInCount());
    }

    @Test
    void testJoinWaitlistAssignsDeterministicQueuePosition() {
        when(waitlistRepository.countByExperienceId("exp-yoga-1")).thenReturn(3L);
        when(waitlistRepository.save(any(ExperienceWaitlistEntity.class))).thenAnswer(i -> i.getArgument(0));

        WaitlistEntryDto entry = experiencesService.joinWaitlist(resident, "exp-yoga-1", "Arjun", "9876543210");
        assertEquals(4, entry.position());
        assertEquals("Arjun", entry.name());
        verify(waitlistRepository, times(1)).save(any(ExperienceWaitlistEntity.class));
    }
}
