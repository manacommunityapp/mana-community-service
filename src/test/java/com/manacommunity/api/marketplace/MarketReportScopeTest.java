package com.manacommunity.api.marketplace;

import com.manacommunity.api.exception.ResourceNotFoundException;
import com.manacommunity.api.marketplace.dto.MarketReportRequest;
import com.manacommunity.api.marketplace.entity.MarketListing;
import com.manacommunity.api.marketplace.entity.MarketReport;
import com.manacommunity.api.marketplace.repository.MarketListingRepository;
import com.manacommunity.api.marketplace.repository.MarketReportRepository;
import com.manacommunity.api.marketplace.service.MarketModerationService;
import com.manacommunity.api.model.Community;
import com.manacommunity.api.user.model.AppUser;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class MarketReportScopeTest {

    private final MarketReportRepository reports = mock(MarketReportRepository.class);
    private final MarketListingRepository listings = mock(MarketListingRepository.class);
    private final MarketModerationService service = new MarketModerationService(reports, listings);

    @Test
    @DisplayName("a report is handled only by its own society")
    void anotherSocietysReportIsNotFound() {
        MarketReport report = new MarketReport();
        report.setCommunity(community(2L));
        MarketListing listing = new MarketListing();
        report.setListing(listing);
        MarketListing.ListingStatus before = listing.getStatus();
        when(reports.findById(5L)).thenReturn(Optional.of(report));
        MarketReportRequest.Moderate request = new MarketReportRequest.Moderate();
        request.setStatus(MarketReport.ReportStatus.ACTION_TAKEN);
        AppUser moderator = new AppUser();
        moderator.setRole("MARKETPLACE_ADMIN");
        moderator.setCommunity(community(1L));

        assertThatThrownBy(() -> service.moderateReport(5L, request, moderator))
                .isInstanceOf(ResourceNotFoundException.class);

        assertThat(listing.getStatus()).isEqualTo(before);
        verify(reports, never()).save(any());
        verify(listings, never()).save(any());
    }

    private static Community community(long id) {
        Community community = new Community();
        community.setId(id);
        return community;
    }
}
