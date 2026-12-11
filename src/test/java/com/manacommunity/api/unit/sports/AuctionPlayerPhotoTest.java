package com.manacommunity.api.unit.sports;

import com.manacommunity.api.sports.util.AuctionPlayerPhoto;
import com.manacommunity.api.user.model.AppUser;
import org.hibernate.LazyInitializationException;
import org.hibernate.proxy.HibernateProxy;
import org.hibernate.proxy.LazyInitializer;
import org.junit.jupiter.api.Test;
import org.mockito.Mockito;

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
    void doesNotTouchAUserThatHasNotBeenLoaded() {
        AppUser notLoaded = mock(AppUser.class, Mockito.withSettings().extraInterfaces(HibernateProxy.class));
        LazyInitializer initializer = mock(LazyInitializer.class);
        when(initializer.isUninitialized()).thenReturn(true);
        when(((HibernateProxy) notLoaded).getHibernateLazyInitializer()).thenReturn(initializer);
        when(notLoaded.getProfilePicUrl()).thenThrow(new LazyInitializationException("no session"));

        assertThat(AuctionPlayerPhoto.urlFor(notLoaded, "Charan Bandi")).isNull();
    }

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
}
