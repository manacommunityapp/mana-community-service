package com.manacommunity.api.unit.sports;

import com.manacommunity.api.sports.util.AuctionPlayerPhoto;
import com.manacommunity.api.user.model.AppUser;
import com.manacommunity.api.user.model.FamilyMember;
import org.hibernate.LazyInitializationException;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

class AuctionPlayerPhotoTest {

    private static AppUser user(String fullName, String profilePicUrl) {
        AppUser user = new AppUser();
        user.setFullName(fullName);
        user.setProfilePicUrl(profilePicUrl);
        return user;
    }

    @Test
    void usesTheProfilePictureOfTheAccountHolder() {
        AppUser ravi = user("Ravi Kumar", "https://cdn.example/ravi.jpg");

        assertThat(AuctionPlayerPhoto.urlFor(ravi, "Ravi Kumar")).isEqualTo("https://cdn.example/ravi.jpg");
    }

    @Test
    void ignoresCaseAndExtraSpacesWhenMatchingTheName() {
        AppUser ravi = user("Ravi  Kumar", "/uploads/ravi.jpg");

        assertThat(AuctionPlayerPhoto.urlFor(ravi, " ravi kumar ")).isEqualTo("/uploads/ravi.jpg");
    }

    @Test
    void doesNotShowTheParentsPictureForAFamilyMember() {
        AppUser parent = user("Ravi Kumar", "https://cdn.example/ravi.jpg");

        assertThat(AuctionPlayerPhoto.urlFor(parent, "Aarav Kumar")).isNull();
    }

    @Test
    void hasNoPictureForPlayersWithoutAnAccount() {
        assertThat(AuctionPlayerPhoto.urlFor(null, "Walk-in Player")).isNull();
    }

    @Test
    void hasNoPictureWhenTheProfileHasNone() {
        assertThat(AuctionPlayerPhoto.urlFor(user("Ravi Kumar", null), "Ravi Kumar")).isNull();
        assertThat(AuctionPlayerPhoto.urlFor(user("Ravi Kumar", "   "), "Ravi Kumar")).isNull();
    }

    /** The sold, pass, withdraw and add-player responses are built after the session has closed. */
    @Test
    void hasNoPictureRatherThanFailingWhenTheSessionIsClosed() {
        AppUser closed = mock(AppUser.class);
        when(closed.getProfilePicUrl()).thenThrow(new LazyInitializationException("no session"));

        assertThat(AuctionPlayerPhoto.urlFor(closed, "Charan Bandi")).isNull();
    }

    @Test
    void neverSendsAnInlineImage() {
        AppUser ravi = user("Ravi Kumar", "data:image/png;base64,iVBORw0KGgo=");

        assertThat(AuctionPlayerPhoto.urlFor(ravi, "Ravi Kumar")).isNull();
    }

    @Test
    void neverSendsAVeryLongValue() {
        AppUser ravi = user("Ravi Kumar", "https://cdn.example/" + "a".repeat(AuctionPlayerPhoto.MAX_URL_LENGTH));

        assertThat(AuctionPlayerPhoto.urlFor(ravi, "Ravi Kumar")).isNull();
    }

    @Test
    void usesFamilyMembersOwnPhotoWhenTheyComeUpInAuction() {
        AppUser parent = user("Ravi Kumar", "https://cdn.example/ravi.jpg");
        FamilyMember son = FamilyMember.builder()
                .id(11L)
                .name("Aarav  Kumar")
                .relation("Son")
                .avatar("/api/media/aarav-photo")
                .build();

        assertThat(AuctionPlayerPhoto.urlFor(parent, List.of(son), " aarav kumar "))
                .isEqualTo("/api/media/aarav-photo");
    }

    @Test
    void ignoresEmojiAvatarOnFamilyMemberAndDoesNotFallbackToParentPhoto() {
        AppUser parent = user("Ravi Kumar", "https://cdn.example/ravi.jpg");
        FamilyMember sonWithEmoji = FamilyMember.builder()
                .id(12L)
                .name("Aarav Kumar")
                .relation("Son")
                .avatar("👦")
                .build();

        assertThat(AuctionPlayerPhoto.urlFor(parent, List.of(sonWithEmoji), "Aarav Kumar")).isNull();
    }

    @Test
    void ignoresInlineOrTempLinksOnFamilyMember() {
        AppUser parent = user("Ravi Kumar", "https://cdn.example/ravi.jpg");
        FamilyMember daughter = FamilyMember.builder()
                .id(13L)
                .name("Ananya Kumar")
                .relation("Daughter")
                .avatar("data:image/png;base64,iVBORw0KGgo=")
                .build();

        assertThat(AuctionPlayerPhoto.urlFor(parent, List.of(daughter), "Ananya Kumar")).isNull();
    }
}
