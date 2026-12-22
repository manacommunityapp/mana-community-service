package com.manacommunity.api.marketplace;

import com.manacommunity.api.exception.ResourceNotFoundException;
import com.manacommunity.api.marketplace.controller.MarketListingController;
import com.manacommunity.api.marketplace.dto.MarketListingResponse;
import com.manacommunity.api.marketplace.entity.MarketListing;
import com.manacommunity.api.marketplace.repository.MarketListingImageRepository;
import com.manacommunity.api.marketplace.repository.MarketListingRepository;
import com.manacommunity.api.marketplace.service.MarketListingService;
import com.manacommunity.api.mobile.MobileMarketplaceController;
import com.manacommunity.api.model.Community;
import com.manacommunity.api.user.model.AppUser;
import com.manacommunity.api.user.security.UserPrincipal;
import com.manacommunity.api.user.service.LoggedInUserService;
import org.junit.jupiter.api.Test;

import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.*;

class MarketListingReadScopeTest {
    private final MarketListingRepository repository = mock(MarketListingRepository.class);
    private final MarketListingService service =
            new MarketListingService(repository, mock(MarketListingImageRepository.class));

    private MarketListing listing(Long communityId) {
        MarketListing listing = new MarketListing();
        listing.setId(42L);
        if (communityId != null) {
            Community community = new Community();
            community.setId(communityId);
            listing.setCommunity(community);
        }
        return listing;
    }

    @Test
    void permitsListingInSelectedCommunity() {
        when(repository.findById(42L)).thenReturn(Optional.of(listing(7L)));
        assertThat(service.getById(42L, 7L).getCommunityId()).isEqualTo(7L);
    }

    @Test
    void rejectsOtherCommunityAndUnscopedListingsWithSameNotFoundResponse() {
        for (Long communityId : new Long[] {8L, null}) {
            when(repository.findById(42L)).thenReturn(Optional.of(listing(communityId)));
            assertThatThrownBy(() -> service.getById(42L, 7L))
                    .isInstanceOf(ResourceNotFoundException.class).hasMessage("Listing not found");
        }
        when(repository.findById(42L)).thenReturn(Optional.empty());
        assertThatThrownBy(() -> service.getById(42L, 7L))
                .isInstanceOf(ResourceNotFoundException.class).hasMessage("Listing not found");
    }

    @Test
    void missingSelectedCommunityDoesNotReadRepository() {
        assertThatThrownBy(() -> service.getById(42L, null)).isInstanceOf(ResourceNotFoundException.class);
        verifyNoInteractions(repository);
    }

    @Test
    void webAndMobileResolveCommunityFromAuthenticatedUser() {
        MarketListingService listingService = mock(MarketListingService.class);
        LoggedInUserService users = mock(LoggedInUserService.class);
        UserPrincipal principal = mock(UserPrincipal.class);
        AppUser user = new AppUser();
        Community community = new Community();
        community.setId(7L);
        user.setCommunity(community);
        when(users.resolve(principal)).thenReturn(user);
        MarketListingResponse response = MarketListingResponse.builder().id(42L).build();
        when(listingService.getById(42L, 7L)).thenReturn(response);
        assertThat(new MarketListingController(listingService, users).getById(42L, principal).getBody())
                .isSameAs(response);
        assertThat(new MobileMarketplaceController(listingService, users).getListing(42L, principal).getBody())
                .isSameAs(response);
        verify(listingService, times(2)).getById(42L, 7L);
    }
}
