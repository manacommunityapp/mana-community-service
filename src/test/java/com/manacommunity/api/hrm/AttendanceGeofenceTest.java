package com.manacommunity.api.hrm;

import com.manacommunity.api.hrm.service.AttendanceGeofence;
import com.manacommunity.api.model.Community;
import com.manacommunity.api.repository.CommunityRepository;
import org.junit.jupiter.api.Test;

import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

class AttendanceGeofenceTest {

    CommunityRepository communities = mock(CommunityRepository.class);
    AttendanceGeofence geofence = new AttendanceGeofence(communities);

    Community society(Integer radius) {
        Community c = Community.builder().id(5L).latitude(12.9716).longitude(77.5946).attendanceRadiusMeters(radius).build();
        when(communities.findById(5L)).thenReturn(Optional.of(c));
        return c;
    }

    @Test
    void aPunchOnTheGroundsIsAccepted() {
        society(200);
        geofence.require(5L, "SELFIE", 12.9720, 77.5950);
    }

    @Test
    void aPunchFarAwayIsRefusedWithTheDistance() {
        society(200);
        assertThatThrownBy(() -> geofence.require(5L, "SELFIE", 12.9850, 77.6100))
                .isInstanceOf(IllegalStateException.class).hasMessageContaining("within 200 m");
    }

    @Test
    void aPhonePunchWithNoLocationIsRefusedOnlyWhenAZoneIsSet() {
        society(200);
        assertThatThrownBy(() -> geofence.require(5L, "GPS", null, null)).hasMessageContaining("location");
        society(null);
        geofence.require(5L, "GPS", null, null);
    }

    @Test
    void gateDevicesAreNotChecked() {
        society(200);
        geofence.require(5L, "BIOMETRIC", null, null);
        geofence.require(null, "SELFIE", null, null);
    }

    @Test
    void theDistanceIsRight() {
        assertThat(AttendanceGeofence.metres(12.9716, 77.5946, 12.9716, 77.5946)).isLessThan(1);
        assertThat(AttendanceGeofence.metres(12.9716, 77.5946, 12.9806, 77.5946)).isBetween(990.0, 1010.0);
    }

    @Test
    void polygonGeofenceAcceptsInsideAndRejectsOutside() {
        com.manacommunity.api.hrm.repository.HrAttendanceZoneRepository zoneRepo =
                mock(com.manacommunity.api.hrm.repository.HrAttendanceZoneRepository.class);
        AttendanceGeofence polyGeofence = new AttendanceGeofence(communities, zoneRepo);

        com.manacommunity.api.hrm.entity.HrAttendanceZone zone = com.manacommunity.api.hrm.entity.HrAttendanceZone.builder()
                .id(1L)
                .communityId(5L)
                .organizationId(1L)
                .zoneName("Gate Campus Polygon")
                .zoneType("POLYGON")
                .polygonVerticesJson("[[12.9700,77.5900],[12.9750,77.5900],[12.9750,77.5980],[12.9700,77.5980]]")
                .isActive(true)
                .build();
        when(zoneRepo.findByCommunityIdAndIsActiveTrue(5L)).thenReturn(java.util.List.of(zone));

        polyGeofence.require(5L, "SELFIE", 12.9725, 77.5940);
        assertThatThrownBy(() -> polyGeofence.require(5L, "SELFIE", 12.9800, 77.6000))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("outside all configured attendance geofence zones");
    }
}
