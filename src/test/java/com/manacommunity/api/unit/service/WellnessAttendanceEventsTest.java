package com.manacommunity.api.unit.service;

import com.manacommunity.api.events.entity.EventBookingRegistration;
import com.manacommunity.api.events.entity.EventCommunity;
import com.manacommunity.api.events.entity.EventSponsor;
import com.manacommunity.api.events.leads.*;
import com.manacommunity.api.events.repository.EventBookingRegistrationRepository;
import com.manacommunity.api.events.repository.EventCommunityRepository;
import com.manacommunity.api.events.repository.EventSponsorRepository;
import com.manacommunity.api.exception.ResourceNotFoundException;
import com.manacommunity.api.model.Community;
import com.manacommunity.api.user.model.AppUser;
import com.manacommunity.api.user.repository.AppUserRepository;
import com.manacommunity.api.wellness.dto.DailyNutritionSummaryDto;
import com.manacommunity.api.wellness.entity.WellnessAppointment;
import com.manacommunity.api.wellness.entity.WellnessProfile;
import com.manacommunity.api.wellness.entity.WellnessProvider;
import com.manacommunity.api.wellness.repository.AccountabilityPartnerRepository;
import com.manacommunity.api.wellness.repository.WellnessAppointmentRepository;
import com.manacommunity.api.wellness.repository.WellnessProfileRepository;
import com.manacommunity.api.wellness.repository.WellnessProviderRepository;
import com.manacommunity.api.wellness.service.WellnessPlanService;
import com.manacommunity.api.wellness.service.WellnessService;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.List;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

@DisplayName("Wellness plans, and event badges and sponsor leads")
class WellnessAttendanceEventsTest {

    @Nested
    @DisplayName("Wellness")
    class Wellness {
        private final WellnessProfileRepository profiles = mock(WellnessProfileRepository.class);
        private final WellnessProviderRepository providers = mock(WellnessProviderRepository.class);
        private final WellnessAppointmentRepository appointments = mock(WellnessAppointmentRepository.class);
        private final WellnessService wellness = mock(WellnessService.class);
        private final WellnessPlanService service = new WellnessPlanService(profiles, providers, appointments, wellness,
                mock(AccountabilityPartnerRepository.class), mock(AppUserRepository.class),
                mock(org.springframework.context.ApplicationEventPublisher.class));
        private final LocalDate tomorrow = LocalDate.now(ZoneId.of("Asia/Kolkata")).plusDays(1);

        private WellnessProvider provider(long community) {
            return WellnessProvider.builder().id(5L).name("Dr. Meena").active(true).communityId(community)
                    .availableOnline(true).availableInPerson(false).consultationFee(new BigDecimal("400")).build();
        }

        @Test
        @DisplayName("Goals come from the profile, with defaults when there is none")
        void goals() {
            when(profiles.findByUserId(1L)).thenReturn(Optional.of(WellnessProfile.builder().dailyCalorieTarget(1800).dailyWaterTargetMl(3000).build()));
            var g = service.goals(1L);
            assertThat(g.calorieTarget()).isEqualTo(1800);
            assertThat(g.waterTarget()).isEqualTo(3000);
            assertThat(g.proteinTarget()).isEqualTo(60);
        }

        @Test
        @DisplayName("The weekly trend averages logged days and counts the current streak")
        void weekly() {
            when(wellness.getDailySummary(eq(1L), any())).thenAnswer(i -> {
                LocalDate d = i.getArgument(1);
                boolean logged = !d.isBefore(LocalDate.now(ZoneId.of("Asia/Kolkata")).minusDays(1));
                return DailyNutritionSummaryDto.builder().date(d).mealCount(logged ? 2 : 0).totalCalories(logged ? 1500 : 0)
                        .totalProtein(new BigDecimal(logged ? "50" : "0")).totalWaterMl(logged ? 2000 : 0).build();
            });
            var w = service.weekly(1L);
            assertThat(w.daysLogged()).isEqualTo(2);
            assertThat(w.streakDays()).isEqualTo(2);
            assertThat(w.avgCalories()).isEqualTo(1500);
            assertThat(w.avgProtein()).isEqualTo(50.0);
        }

        @Test
        @DisplayName("A booked slot is not offered again and cannot be booked twice")
        void booking() {
            when(providers.findById(5L)).thenReturn(Optional.of(provider(1)));
            when(appointments.findByProviderIdAndApptDateAndStatusNot(5L, tomorrow, "CANCELLED"))
                    .thenReturn(List.of(WellnessAppointment.builder().timeSlot("10:00").build()));
            var slots = service.slots(5L, tomorrow, 1L);
            assertThat(slots).filteredOn(s -> s.time().equals("10:00")).allMatch(s -> !s.available());
            assertThat(slots).filteredOn(s -> s.time().equals("11:00")).allMatch(s -> s.available());

            assertThatThrownBy(() -> service.book(2L, 1L, new WellnessPlanService.BookingRequest(5L, tomorrow.toString(), "10:00", "ONLINE")))
                    .isInstanceOf(IllegalStateException.class);
            assertThatThrownBy(() -> service.book(2L, 1L, new WellnessPlanService.BookingRequest(5L, tomorrow.toString(), "11:00", "IN_PERSON")))
                    .isInstanceOf(IllegalArgumentException.class);
            assertThatThrownBy(() -> service.book(2L, 1L, new WellnessPlanService.BookingRequest(5L, tomorrow.toString(), "10:30", "ONLINE")))
                    .isInstanceOf(IllegalArgumentException.class);

            when(appointments.saveAndFlush(any())).thenAnswer(i -> { WellnessAppointment a = i.getArgument(0); a.setId(9L); return a; });
            var booked = service.book(2L, 1L, new WellnessPlanService.BookingRequest(5L, tomorrow.toString(), "11:00", "online"));
            assertThat(booked.bookingRef()).startsWith("WEL-");
            assertThat(booked.fee()).isEqualByComparingTo("400");
            assertThat(booked.sessionMode()).isEqualTo("ONLINE");
        }

        @Test
        @DisplayName("Providers of another society are not visible")
        void otherSociety() {
            when(providers.findById(5L)).thenReturn(Optional.of(provider(2)));
            assertThatThrownBy(() -> service.slots(5L, tomorrow, 1L)).isInstanceOf(ResourceNotFoundException.class);
        }
    }

    @Nested
    @DisplayName("Event badges and sponsor leads")
    class Events {
        private final EventCommunityRepository events = mock(EventCommunityRepository.class);
        private final EventSponsorRepository sponsors = mock(EventSponsorRepository.class);
        private final EventBookingRegistrationRepository bookings = mock(EventBookingRegistrationRepository.class);
        private final EventSponsorStallCodeRepository codes = mock(EventSponsorStallCodeRepository.class);
        private final EventSponsorLeadRepository leads = mock(EventSponsorLeadRepository.class);
        private final EventOutreachService service = new EventOutreachService(events, sponsors, bookings, codes, leads);

        private final Community society = Community.builder().id(1L).build();
        private final EventCommunity diwali = EventCommunity.builder().id(3L).title("Diwali Mela").community(society).build();

        private EventSponsor sponsor() {
            EventSponsor s = new EventSponsor();
            s.setId(7L);
            s.setName("Sri Ganesh Sweets");
            s.setEvent(diwali);
            s.setCommunity(society);
            return s;
        }

        private EventSponsorStallCode code() {
            EventSponsorStallCode c = new EventSponsorStallCode();
            c.setSponsorId(7L);
            c.setCode("ABCDEFGHJKLM");
            return c;
        }

        @Test
        @DisplayName("A visitor who does not share their number leaves only their name")
        void leadWithoutPhone() {
            when(codes.findByCode("ABCDEFGHJKLM")).thenReturn(Optional.of(code()));
            when(sponsors.findById(7L)).thenReturn(Optional.of(sponsor()));
            when(leads.findBySponsorIdAndUserId(7L, 10L)).thenReturn(Optional.empty());
            AppUser asha = AppUser.builder().id(10L).fullName("Asha Rao").phone("9000000003").build();

            var res = service.recordLead(asha, 1L, "mana-stall:abcdefghjklm", false);
            assertThat(res.sponsorName()).isEqualTo("Sri Ganesh Sweets");
            verify(leads).saveAndFlush(argThat(l -> l.getPhone() == null && !l.isSharedContact() && l.getCommunityId() == 1L));

            service.recordLead(asha, 1L, "ABCDEFGHJKLM", true);
            verify(leads).saveAndFlush(argThat(l -> "9000000003".equals(l.getPhone()) && l.isSharedContact()));
        }

        @Test
        @DisplayName("Stall codes and leads of another society are refused")
        void otherSociety() {
            when(codes.findByCode("ABCDEFGHJKLM")).thenReturn(Optional.of(code()));
            when(sponsors.findById(7L)).thenReturn(Optional.of(sponsor()));
            AppUser outsider = AppUser.builder().id(11L).fullName("Ravi").build();
            assertThatThrownBy(() -> service.recordLead(outsider, 2L, "ABCDEFGHJKLM", true)).isInstanceOf(IllegalArgumentException.class);
            assertThatThrownBy(() -> service.leads(7L, 2L)).isInstanceOf(ResourceNotFoundException.class);
            assertThatThrownBy(() -> service.stallCode(7L, 2L)).isInstanceOf(ResourceNotFoundException.class);
            assertThatThrownBy(() -> service.badgesPdf(3L, 2L)).isInstanceOf(ResourceNotFoundException.class);
            verify(leads, never()).saveAndFlush(any());
        }

        @Test
        @DisplayName("Badges are a PDF of active registrations")
        void badges() {
            when(events.findById(3L)).thenReturn(Optional.of(diwali));
            EventBookingRegistration a = new EventBookingRegistration();
            a.setId(1L); a.setParticipantName("Asha Rao"); a.setPassType("VIP"); a.setRegCode("REG-1"); a.setStatus("CONFIRMED"); a.setCommunity(society);
            EventBookingRegistration gone = new EventBookingRegistration();
            gone.setId(2L); gone.setParticipantName("Cancelled"); gone.setStatus("CANCELLED");
            when(bookings.findByMainEventIdOrderByCreatedAtDesc(3L)).thenReturn(List.of(a, gone));
            when(bookings.findByActivityId(anyString())).thenReturn(List.of(a));
            byte[] pdf = service.badgesPdf(3L, 1L);
            assertThat(new String(pdf, 0, 5)).isEqualTo("%PDF-");

            when(bookings.findByMainEventIdOrderByCreatedAtDesc(3L)).thenReturn(List.of(gone));
            when(bookings.findByActivityId(anyString())).thenReturn(List.of());
            assertThatThrownBy(() -> service.badgesPdf(3L, 1L)).isInstanceOf(IllegalStateException.class);
        }
    }
}
