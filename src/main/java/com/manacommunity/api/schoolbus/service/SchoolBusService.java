package com.manacommunity.api.schoolbus.service;

import com.manacommunity.api.schoolbus.dto.RegisterChildRequest;
import com.manacommunity.api.schoolbus.entity.BusTripLog;
import com.manacommunity.api.schoolbus.entity.RegisteredChild;
import com.manacommunity.api.schoolbus.repository.BusTripLogRepository;
import com.manacommunity.api.schoolbus.repository.RegisteredChildRepository;
import com.manacommunity.api.mobile.schoolbus.SchoolBus;
import com.manacommunity.api.mobile.schoolbus.SchoolBusRepository;
import com.manacommunity.api.user.model.AppUser;
import lombok.RequiredArgsConstructor;
import org.springframework.data.domain.PageRequest;
import org.springframework.stereotype.Service;
import java.util.List;
import java.util.Map;

@Service
@RequiredArgsConstructor
public class SchoolBusService {

    private final RegisteredChildRepository childRepo;
    private final BusTripLogRepository tripRepo;
    private final SchoolBusRepository busRepo;

    public List<RegisteredChild> getMyChildren(AppUser user) {
        return childRepo.findByParentIdAndStatus(user.getId(), "ACTIVE");
    }

    public RegisteredChild registerChild(RegisterChildRequest req, AppUser user) {
        return childRepo.save(RegisteredChild.builder()
                .parent(user).community(user.getCommunity())
                .name(req.getName()).grade(req.getGrade())
                .schoolName(req.getSchoolName()).busId(req.getBusId())
                .stopName(req.getStopName()).status("ACTIVE").build());
    }

    public List<BusTripLog> getTrips(Long childId, int limit) {
        return tripRepo.findByChildIdOrderByTripDateDesc(childId, PageRequest.of(0, limit));
    }

    public Map<String, Object> getBusLocation(Long busId, Long communityId) {
        SchoolBus bus = busRepo.findByIdAndCommunityId(busId, communityId)
                .orElseThrow(() -> new org.springframework.web.server.ResponseStatusException(
                        org.springframework.http.HttpStatus.NOT_FOUND, "Bus not found"));
        if (bus.getCurrentLat() == null || bus.getCurrentLng() == null) {
            throw new org.springframework.web.server.ResponseStatusException(
                    org.springframework.http.HttpStatus.NOT_FOUND, "No GPS location has been reported for this bus");
        }
        return Map.of("busId", bus.getId(), "lat", bus.getCurrentLat(), "lng", bus.getCurrentLng(),
                "status", bus.getStatus(), "lastUpdated", bus.getLocationUpdatedAt());
    }
}
