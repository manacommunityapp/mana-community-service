package com.manacommunity.api.unit;

import com.manacommunity.api.exception.InvalidInputException;
import com.manacommunity.api.repository.CommunityRepository;
import com.manacommunity.api.sports.repository.SportsEventRegistrationRepository;
import com.manacommunity.api.user.dto.FamilyMemberRequest;
import com.manacommunity.api.user.dto.FamilyMemberResponse;
import com.manacommunity.api.user.model.AppUser;
import com.manacommunity.api.user.model.FamilyMember;
import com.manacommunity.api.user.repository.AppUserRepository;
import com.manacommunity.api.user.repository.FamilyMemberRepository;
import com.manacommunity.api.user.service.impl.FamilyMemberServiceImpl;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.time.LocalDate;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class FamilyMemberPhotoValidationTest {

    @Mock private FamilyMemberRepository repository;
    @Mock private CommunityRepository communityRepository;
    @Mock private SportsEventRegistrationRepository sportsEventRegistrationRepository;
    @Mock private AppUserRepository appUserRepository;

    private FamilyMemberServiceImpl service;
    private AppUser owner;

    @BeforeEach
    void setUp() {
        service = new FamilyMemberServiceImpl(
                repository,
                communityRepository,
                sportsEventRegistrationRepository,
                appUserRepository
        );
        owner = new AppUser();
        owner.setId(10L);
        owner.setFullName("Ravi Kumar");
    }

    @Test
    void savesAndReturnsPhotoUrlWhenAddingFamilyMemberWithUploadedPhoto() {
        when(repository.save(any(FamilyMember.class))).thenAnswer(inv -> {
            FamilyMember saved = inv.getArgument(0);
            saved.setId(55L);
            return saved;
        });

        FamilyMemberRequest req = FamilyMemberRequest.builder()
                .name("Aarav Kumar")
                .relation("Son")
                .dob("2015-04-10")
                .gender("Male")
                .avatar("👦")
                .photoUrl("/api/media/aarav-uuid")
                .build();

        FamilyMemberResponse res = service.addFamilyMember(req, owner, 1L);

        assertThat(res.getAvatar()).isEqualTo("/api/media/aarav-uuid");
        assertThat(res.getPhotoUrl()).isEqualTo("/api/media/aarav-uuid");
    }

    @Test
    void clearsPhotoUrlBackToEmojiOnUpdate() {
        FamilyMember existing = FamilyMember.builder()
                .id(55L)
                .user(owner)
                .name("Aarav Kumar")
                .relation("Son")
                .gender("Male")
                .age(11)
                .avatar("/api/media/aarav-uuid")
                .build();
        when(repository.findById(55L)).thenReturn(Optional.of(existing));
        when(repository.save(any(FamilyMember.class))).thenAnswer(inv -> inv.getArgument(0));

        FamilyMemberRequest req = FamilyMemberRequest.builder()
                .name("Aarav Kumar")
                .relation("Son")
                .photoUrl("")
                .avatar("👦")
                .build();

        FamilyMemberResponse res = service.updateFamilyMember(55L, req, owner, 1L);

        assertThat(res.getAvatar()).isEqualTo("👦");
        assertThat(res.getPhotoUrl()).isNull();
    }

    @Test
    void rejectsInlineDataUriAndJavascriptLinks() {
        FamilyMemberRequest inlineReq = FamilyMemberRequest.builder()
                .name("Aarav Kumar")
                .relation("Son")
                .photoUrl("data:image/png;base64,iVBORw0KGgo=")
                .build();

        assertThatThrownBy(() -> service.addFamilyMember(inlineReq, owner, 1L))
                .isInstanceOf(InvalidInputException.class)
                .hasMessageContaining("Inline or unsupported photo links");

        FamilyMemberRequest jsReq = FamilyMemberRequest.builder()
                .name("Aarav Kumar")
                .relation("Son")
                .photoUrl("javascript:alert(1)")
                .build();

        assertThatThrownBy(() -> service.addFamilyMember(jsReq, owner, 1L))
                .isInstanceOf(InvalidInputException.class)
                .hasMessageContaining("Inline or unsupported photo links");
    }

    @Test
    void rejectsFutureDobInvalidPhoneAndInvalidEmail() {
        String futureDob = LocalDate.now().plusDays(5).toString();
        FamilyMemberRequest futureReq = FamilyMemberRequest.builder()
                .name("Aarav Kumar")
                .relation("Son")
                .dob(futureDob)
                .build();
        assertThatThrownBy(() -> service.addFamilyMember(futureReq, owner, 1L))
                .isInstanceOf(InvalidInputException.class)
                .hasMessageContaining("future");

        FamilyMemberRequest badPhoneReq = FamilyMemberRequest.builder()
                .name("Aarav Kumar")
                .relation("Son")
                .phone("123")
                .build();
        assertThatThrownBy(() -> service.addFamilyMember(badPhoneReq, owner, 1L))
                .isInstanceOf(InvalidInputException.class)
                .hasMessageContaining("phone number");

        FamilyMemberRequest badEmailReq = FamilyMemberRequest.builder()
                .name("Aarav Kumar")
                .relation("Son")
                .email("invalid-email")
                .build();
        assertThatThrownBy(() -> service.addFamilyMember(badEmailReq, owner, 1L))
                .isInstanceOf(InvalidInputException.class)
                .hasMessageContaining("email");
    }

    @Test
    void acceptsMediaDownloadUrlWhenUpdatingFamilyMemberPhoto() {
        FamilyMember existing = FamilyMember.builder()
                .id(154L)
                .user(owner)
                .name("Meera Rao")
                .relation("Daughter")
                .gender("Female")
                .age(12)
                .avatar("👧")
                .build();
        when(repository.findById(154L)).thenReturn(Optional.of(existing));
        when(repository.save(any(FamilyMember.class))).thenAnswer(inv -> inv.getArgument(0));

        String mediaDownloadUrl = "/api/media/550e8400-e29b-41d4-a716-446655440000/download";
        FamilyMemberRequest req = FamilyMemberRequest.builder()
                .name("Meera Rao")
                .relation("Daughter")
                .avatar("👧")
                .photoUrl(mediaDownloadUrl)
                .build();

        FamilyMemberResponse res = service.updateFamilyMember(154L, req, owner, 1L);

        assertThat(res.getAvatar()).isEqualTo(mediaDownloadUrl);
        assertThat(res.getPhotoUrl()).isEqualTo(mediaDownloadUrl);
    }

    @Test
    void rejectsFieldsExceedingDatabaseColumnLengths() {
        FamilyMemberRequest longEmailReq = FamilyMemberRequest.builder()
                .name("Aarav Kumar")
                .relation("Son")
                .email("a".repeat(95) + "@test.com")
                .build();
        assertThatThrownBy(() -> service.addFamilyMember(longEmailReq, owner, 1L))
                .isInstanceOf(InvalidInputException.class)
                .hasMessageContaining("Email cannot exceed 100");

        FamilyMemberRequest longBloodGroupReq = FamilyMemberRequest.builder()
                .name("Aarav Kumar")
                .relation("Son")
                .bloodGroup("O-POSITIVE-VERIFIED-LONG")
                .build();
        assertThatThrownBy(() -> service.addFamilyMember(longBloodGroupReq, owner, 1L))
                .isInstanceOf(InvalidInputException.class)
                .hasMessageContaining("Blood group cannot exceed 20");

        FamilyMemberRequest longGenderReq = FamilyMemberRequest.builder()
                .name("Aarav Kumar")
                .relation("Son")
                .gender("X".repeat(25))
                .build();
        assertThatThrownBy(() -> service.addFamilyMember(longGenderReq, owner, 1L))
                .isInstanceOf(InvalidInputException.class)
                .hasMessageContaining("Gender cannot exceed 20");
    }
}
