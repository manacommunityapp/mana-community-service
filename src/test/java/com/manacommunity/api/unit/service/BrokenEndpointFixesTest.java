package com.manacommunity.api.unit.service;

import com.manacommunity.api.exception.ResourceNotFoundException;
import com.manacommunity.api.homeservices.dto.StaffAttendanceRequest;
import com.manacommunity.api.homeservices.model.DomesticStaff;
import com.manacommunity.api.homeservices.model.StaffAttendance;
import com.manacommunity.api.homeservices.repository.DomesticStaffRepository;
import com.manacommunity.api.homeservices.service.StaffAttendanceService;
import com.manacommunity.api.homeservices.service.StaffGateOtpService;
import com.manacommunity.api.model.Community;
import com.manacommunity.api.notification.dto.SmsOtpResponse;
import com.manacommunity.api.notification.enums.OtpPurpose;
import com.manacommunity.api.notification.service.SmsOtpService;
import com.manacommunity.api.sports.challenge.SportsOpenChallenge;
import com.manacommunity.api.sports.challenge.SportsOpenChallengeRepository;
import com.manacommunity.api.sports.challenge.SportsOpenChallengeService;
import com.manacommunity.api.user.model.AppUser;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

@DisplayName("Server pieces the apps called but that did not exist")
class BrokenEndpointFixesTest {

    private static AppUser user(long id, long community) {
        return AppUser.builder().id(id).fullName("User " + id).flatNo("A-" + id).community(Community.builder().id(community).build()).build();
    }

    @Nested
    @DisplayName("Sports open challenges")
    class Challenges {
        private final SportsOpenChallengeRepository repo = mock(SportsOpenChallengeRepository.class);
        private final SportsOpenChallengeService service = new SportsOpenChallengeService(repo);

        @Test
        @DisplayName("A challenge is posted as the signed-in resident and another resident of the society accepts it once")
        void postAndAccept() {
            when(repo.save(any())).thenAnswer(i -> { SportsOpenChallenge c = i.getArgument(0); if (c.getId() == null) c.setId(1L); return c; });
            var posted = service.create(user(10, 1), new SportsOpenChallengeService.CreateRequest(" Doubles ", "badminton", "2v2", "Court 1", "6:30 PM", null));
            assertThat(posted.sport()).isEqualTo("BADMINTON");
            assertThat(posted.creatorId()).isEqualTo(10L);

            SportsOpenChallenge saved = SportsOpenChallenge.builder().id(1L).communityId(1L).sport("BADMINTON").title("Doubles")
                    .format("2v2").creatorUserId(10L).build();
            when(repo.findById(1L)).thenReturn(Optional.of(saved));
            assertThatThrownBy(() -> service.accept(user(10, 1), 1L)).isInstanceOf(IllegalStateException.class);
            assertThatThrownBy(() -> service.accept(user(30, 2), 1L)).isInstanceOf(ResourceNotFoundException.class);
            var accepted = service.accept(user(20, 1), 1L);
            assertThat(accepted.status()).isEqualTo("ACCEPTED");
            assertThat(accepted.challengerName()).isEqualTo("User 20");
            assertThatThrownBy(() -> service.accept(user(21, 1), 1L)).isInstanceOf(IllegalStateException.class);
            assertThatThrownBy(() -> service.cancel(user(20, 1), 1L)).isInstanceOf(IllegalStateException.class);
        }

        @Test
        @DisplayName("Title, sport and format are required")
        void required() {
            assertThatThrownBy(() -> service.create(user(10, 1), new SportsOpenChallengeService.CreateRequest(" ", "CHESS", "1v1", null, null, null)))
                    .isInstanceOf(IllegalArgumentException.class);
            verify(repo, never()).save(any());
        }
    }

    @Nested
    @DisplayName("Domestic staff entry by code at the gate")
    class StaffGateOtp {
        private final DomesticStaffRepository staffRepo = mock(DomesticStaffRepository.class);
        private final SmsOtpService sms = mock(SmsOtpService.class);
        private final StaffAttendanceService attendance = mock(StaffAttendanceService.class);
        private final StaffGateOtpService service = new StaffGateOtpService(staffRepo, sms, attendance);
        private final DomesticStaff maid = DomesticStaff.builder().id(5L).name("Lakshmi").phone("9000000009")
                .community(Community.builder().id(1L).build()).build();

        @Test
        @DisplayName("The code goes to the staff member's phone; a correct code records the check-in")
        void sendAndVerify() {
            when(staffRepo.findById(5L)).thenReturn(Optional.of(maid));
            SmsOtpResponse sent = SmsOtpResponse.builder().maskedPhone("90******09").build();
            when(sms.sendOtp(argThat(r -> r.getPurpose() == OtpPurpose.STAFF_GATE_ENTRY && "9000000009".equals(r.getPhoneNumber())), isNull()))
                    .thenReturn(sent);
            assertThat(service.requestOtp(5L, user(1, 1))).containsEntry("maskedPhone", "90******09");

            service.verifyOtp(5L, " 123456 ", "Main", user(1, 1));
            verify(sms).verifyOtp(argThat(r -> "123456".equals(r.getOtp()) && r.getPurpose() == OtpPurpose.STAFF_GATE_ENTRY));
            verify(attendance).markAttendance(argThat((StaffAttendanceRequest r) -> r.getStaffId() == 5L
                    && r.getStatus() == StaffAttendance.AttendanceStatus.CHECKED_IN && "Main".equals(r.getCheckInGate())), any());
        }

        @Test
        @DisplayName("Another society's staff is not found, and nothing is recorded")
        void otherSociety() {
            when(staffRepo.findById(5L)).thenReturn(Optional.of(maid));
            assertThatThrownBy(() -> service.requestOtp(5L, user(1, 2))).isInstanceOf(ResourceNotFoundException.class);
            assertThatThrownBy(() -> service.verifyOtp(5L, "1", null, user(1, 2))).isInstanceOf(ResourceNotFoundException.class);
            verifyNoInteractions(sms, attendance);
        }
    }

    @Test
    @DisplayName("Khata replies carry no account data")
    void khataViews() {
        assertThat(com.manacommunity.api.controller.KhataController.PartyView.class.getRecordComponents())
                .extracting(c -> c.getName()).doesNotContain("user").contains("type", "balance");
        assertThat(com.manacommunity.api.controller.KhataController.EntryView.class.getRecordComponents())
                .extracting(c -> c.getName()).doesNotContain("party").contains("partyId", "date");
    }
}
