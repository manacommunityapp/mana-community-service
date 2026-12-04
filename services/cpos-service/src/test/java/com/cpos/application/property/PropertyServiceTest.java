package com.cpos.application.property;

import com.cpos.domain.property.model.Property;
import com.cpos.domain.property.repository.PropertyRepository;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageImpl;
import org.springframework.data.domain.PageRequest;

import java.math.BigDecimal;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;

@ExtendWith(MockitoExtension.class)
class PropertyServiceTest {

    @Mock
    private PropertyRepository propertyRepository;

    @InjectMocks
    private PropertyService propertyService;

    @Test
    void createProperty_generatesCodeAndInitializesDefaults() {
        UUID communityId = UUID.fromString("abcdef12-3456-7890-abcd-ef1234567890");
        Property input = Property.builder()
                .communityId(communityId)
                .propertyTypeCode("APARTMENT")
                .unitNumber("A-101")
                .build();

        when(propertyRepository.save(any(Property.class))).thenAnswer(inv -> inv.getArgument(0));

        Property saved = propertyService.createProperty(input);

        assertEquals("CPOS-ABCDEF12-A101", saved.getPropertyCode());
        assertEquals("ACTIVE", saved.getPropertyStatus());
        assertEquals("VACANT", saved.getOccupancyStatus());
        assertEquals("READY", saved.getConstructionStatus());
        verify(propertyRepository).save(input);
    }

    @Test
    void updateOccupancyAndMarketValue_andSoftDelete_persistChanges() {
        UUID propertyId = UUID.randomUUID();
        Property existing = Property.builder()
                .propertyCode("CPOS-11112222-B202")
                .occupancyStatus("VACANT")
                .build();
        existing.setId(propertyId);

        when(propertyRepository.findById(propertyId)).thenReturn(Optional.of(existing));
        when(propertyRepository.save(any(Property.class))).thenAnswer(inv -> inv.getArgument(0));

        Property occupied = propertyService.updateOccupancyStatus(propertyId, "OCCUPIED");
        assertEquals("OCCUPIED", occupied.getOccupancyStatus());

        Property valued = propertyService.updateMarketValue(propertyId, new BigDecimal("8500000.00"));
        assertEquals(new BigDecimal("8500000.00"), valued.getCurrentMarketValue());

        propertyService.deleteProperty(propertyId);
        assertTrue(existing.getIsDeleted());
        verify(propertyRepository, times(3)).save(existing);
    }

    @Test
    void getCommunityProperties_delegatesTenantScopedSearch() {
        UUID tenantId = UUID.randomUUID();
        UUID communityId = UUID.randomUUID();
        PageRequest pageRequest = PageRequest.of(0, 10);
        Property sample = Property.builder().propertyCode("CPOS-TEST-101").build();
        Page<Property> expected = new PageImpl<>(List.of(sample));

        when(propertyRepository.searchProperties(tenantId, communityId, "VILLA", "ACTIVE", pageRequest))
                .thenReturn(expected);

        Page<Property> result = propertyService.getCommunityProperties(
                tenantId, communityId, "VILLA", "ACTIVE", pageRequest);

        assertEquals(1, result.getTotalElements());
        assertEquals("CPOS-TEST-101", result.getContent().get(0).getPropertyCode());
    }
}
