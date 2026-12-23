package com.manacommunity.api.unit.service;

import com.manacommunity.api.groupbuying.dto.SubmitVendorOfferRequest;
import com.manacommunity.api.groupbuying.model.CommunityDemand;
import com.manacommunity.api.groupbuying.model.CommunityDemandOffer;
import com.manacommunity.api.groupbuying.model.DemandStatus;
import com.manacommunity.api.groupbuying.repository.CommunityDemandRepository;
import com.manacommunity.api.groupbuying.service.GroupBuyingService;
import com.manacommunity.api.model.Community;
import com.manacommunity.api.user.model.AppUser;
import jakarta.persistence.EntityManager;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.test.util.ReflectionTestUtils;

import java.math.BigDecimal;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;

@ExtendWith(MockitoExtension.class)
class GroupBuyingOfferIdentityTest {
    @Mock private CommunityDemandRepository demands;
    @Mock private EntityManager entityManager;
    @InjectMocks private GroupBuyingService service;

    @Test
    void submittedOfferResponseContainsThePersistedIdentity() {
        ReflectionTestUtils.setField(service, "entityManager", entityManager);
        var community = new Community();
        community.setId(1L);
        var vendor = new AppUser();
        vendor.setId(4L);
        vendor.setFullName("Local QA vendor");
        vendor.setRole("VENDOR");
        vendor.setCommunity(community);
        var demand = CommunityDemand.builder().id(31L).community(community).status(DemandStatus.OPEN).build();
        when(demands.findById(31L)).thenReturn(Optional.of(demand));
        doAnswer(invocation -> {
            CommunityDemandOffer offer = invocation.getArgument(0);
            offer.setId(77L);
            return null;
        }).when(entityManager).persist(any(CommunityDemandOffer.class));
        var request = new SubmitVendorOfferRequest();
        request.setOfferedPrice(new BigDecimal("275"));
        request.setMinimumQty(2);

        var response = service.submitVendorOffer(31L, vendor, request);
        assertEquals("77", response.getId());
        assertEquals("31", response.getDemandId());
        assertEquals("VND-4", response.getVendorId());
        assertEquals(new BigDecimal("275"), response.getOfferedPrice());
        verify(entityManager).flush();
    }
}
