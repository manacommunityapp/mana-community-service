package com.manacommunity.api.fresh.city.service;

import com.manacommunity.api.fresh.city.dto.CityDto;
import com.manacommunity.api.fresh.city.dto.ServiceZoneDto;
import com.manacommunity.api.fresh.city.dto.ServiceabilityResolutionDto;
import com.manacommunity.api.fresh.city.model.FreshCity;
import com.manacommunity.api.fresh.city.model.FreshServiceZone;
import com.manacommunity.api.fresh.city.model.FreshServiceZonePostalCode;
import com.manacommunity.api.fresh.city.repository.FreshCityRepository;
import com.manacommunity.api.fresh.city.repository.FreshServiceZonePostalCodeRepository;
import com.manacommunity.api.fresh.city.repository.FreshServiceZoneRepository;
import com.manacommunity.api.model.Community;
import com.manacommunity.api.repository.CommunityRepository;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.stream.Collectors;

@Slf4j
@Service
@RequiredArgsConstructor
public class FreshCityService {

    private final FreshCityRepository cityRepository;
    private final FreshServiceZoneRepository zoneRepository;
    private final FreshServiceZonePostalCodeRepository postalCodeRepository;
    private final CommunityRepository communityRepository;

    @org.springframework.beans.factory.annotation.Autowired(required = false)
    private com.manacommunity.api.fresh.city.repository.FreshSectorRepository sectorRepository;

    @org.springframework.beans.factory.annotation.Autowired(required = false)
    private com.manacommunity.api.fresh.city.repository.FreshFulfilmentLocationRepository locationRepository;

    @org.springframework.beans.factory.annotation.Autowired(required = false)
    private com.manacommunity.api.fresh.vendor.repository.FreshVendorServiceZoneRepository vendorServiceZoneRepository;

    @org.springframework.beans.factory.annotation.Autowired(required = false)
    private com.manacommunity.api.vendor.repository.VmsVendorRepository vendorRepository;

    @Transactional(readOnly = true)
    public List<CityDto> getAllActiveCities() {
        return cityRepository.findByIsActiveTrue().stream()
                .map(this::mapCityToDto)
                .collect(Collectors.toList());
    }

    @Transactional(readOnly = true)
    public List<ServiceZoneDto> getServiceZonesByCity(Long cityId) {
        return zoneRepository.findByCityIdAndIsActiveTrue(cityId).stream()
                .map(this::mapZoneToDto)
                .collect(Collectors.toList());
    }

    @Transactional(readOnly = true)
    public ServiceabilityResolutionDto resolveServiceability(String postalCode, Long communityId) {
        return resolveServiceability(postalCode, communityId, null, null);
    }

    @Transactional(readOnly = true)
    public ServiceabilityResolutionDto resolveServiceability(String postalCode, Long communityId, Double lat, Double lng) {
        // 1. Resolve via Community (Sector -> Zone -> City) if provided
        if (communityId != null) {
            Optional<Community> commOpt = communityRepository.findById(communityId);
            if (commOpt.isPresent()) {
                Community c = commOpt.get();
                if (c.getServiceZone() != null && Boolean.TRUE.equals(c.getServiceZone().getIsActive())) {
                    return buildResolution(c.getServiceZone(), c.getSector(), postalCode,
                            "Community '" + c.getName() + "' is fully serviceable in zone " + c.getServiceZone().getName());
                }
            }
        }

        // 2. Resolve via Polygon geofence if lat/lng provided
        if (lat != null && lng != null) {
            for (FreshServiceZone z : zoneRepository.findAll()) {
                if (Boolean.TRUE.equals(z.getIsActive()) && z.getPolygon() != null && !z.getPolygon().isBlank()
                        && isPointInPolygon(lat, lng, z.getPolygon())) {
                    return buildResolution(z, null, postalCode,
                            "Coordinates within serviceable polygon for " + z.getCity().getName() + " (" + z.getName() + ")");
                }
            }
        }

        // 3. Resolve via Postal Code
        if (postalCode != null && !postalCode.isBlank()) {
            List<FreshServiceZonePostalCode> zonePostals = postalCodeRepository.findByPostalCode(postalCode.trim());
            for (FreshServiceZonePostalCode zp : zonePostals) {
                FreshServiceZone z = zp.getZone();
                if (z != null && Boolean.TRUE.equals(z.getIsActive())) {
                    return buildResolution(z, null, postalCode,
                            "Postal code " + postalCode + " is serviceable in " + z.getCity().getName() + " (" + z.getName() + ")");
                }
            }
        }

        return ServiceabilityResolutionDto.builder()
                .isServiceable(false)
                .postalCode(postalCode)
                .message("Location is currently outside active service zones. Expanding soon!")
                .build();
    }

    /**
     * Ray-casting algorithm for polygon string formatted as "lat1,lng1;lat2,lng2;..."
     */
    public boolean isPointInPolygon(double lat, double lng, String polygonStr) {
        if (polygonStr == null || polygonStr.isBlank()) return false;
        String[] pts = polygonStr.split(";");
        if (pts.length < 3) return false;
        double[] polyLat = new double[pts.length];
        double[] polyLng = new double[pts.length];
        for (int i = 0; i < pts.length; i++) {
            String[] pair = pts[i].trim().split(",");
            if (pair.length < 2) return false;
            polyLat[i] = Double.parseDouble(pair[0].trim());
            polyLng[i] = Double.parseDouble(pair[1].trim());
        }
        boolean inside = false;
        for (int i = 0, j = pts.length - 1; i < pts.length; j = i++) {
            boolean intersect = ((polyLng[i] > lng) != (polyLng[j] > lng))
                    && (lat < (polyLat[j] - polyLat[i]) * (lng - polyLng[i]) / (polyLng[j] - polyLng[i] + 1e-12) + polyLat[i]);
            if (intersect) inside = !inside;
        }
        return inside;
    }

    @Transactional
    public CityDto launchNewCity(String code, String name, String state, String operatingHours,
                                 java.time.LocalTime defaultCutoffTime, String allowedPaymentMethods,
                                 String initialZoneName, String initialZoneCode, String polygon,
                                 String initialSectorName, String darkStoreName) {
        FreshCity city = cityRepository.findByCode(code.toUpperCase())
                .orElseGet(() -> FreshCity.builder()
                        .code(code.toUpperCase())
                        .name(name)
                        .state(state)
                        .operatingHours(operatingHours != null ? operatingHours : "06:00-23:00")
                        .defaultCutoffTime(defaultCutoffTime != null ? defaultCutoffTime : java.time.LocalTime.of(22, 0))
                        .allowedPaymentMethods(allowedPaymentMethods != null ? allowedPaymentMethods : "WALLET,UPI,CARD,COD")
                        .build());
        city = cityRepository.save(city);

        FreshServiceZone zone = FreshServiceZone.builder()
                .city(city)
                .name(initialZoneName != null ? initialZoneName : name + " Central")
                .code(initialZoneCode != null ? initialZoneCode : city.getCode() + "-CEN")
                .deliveryCutoffTime(city.getDefaultCutoffTime())
                .polygon(polygon)
                .build();
        zone = zoneRepository.save(zone);
        city.getServiceZones().add(zone);

        if (sectorRepository != null && initialSectorName != null) {
            sectorRepository.save(com.manacommunity.api.fresh.city.model.FreshSector.builder()
                    .city(city)
                    .zone(zone)
                    .name(initialSectorName)
                    .code(zone.getCode() + "-SEC1")
                    .build());
        }
        if (locationRepository != null && darkStoreName != null) {
            locationRepository.save(com.manacommunity.api.fresh.city.model.FreshFulfilmentLocation.builder()
                    .city(city)
                    .zone(zone)
                    .name(darkStoreName)
                    .locationType(com.manacommunity.api.fresh.city.model.FulfilmentLocationType.DARK_STORE)
                    .build());
        }
        return mapCityToDto(city);
    }

    public List<com.manacommunity.api.fresh.city.model.FreshSector> getSectorsByZone(Long zoneId) {
        return sectorRepository != null ? sectorRepository.findByZoneIdAndIsActiveTrue(zoneId) : List.of();
    }

    @Transactional(readOnly = true)
    public List<java.util.Map<String, Object>> getFulfilmentLocations(Long cityId) {
        if (locationRepository == null) return List.of();
        var locs = cityId != null ? locationRepository.findByCityId(cityId) : locationRepository.findAll();
        return locs.stream().map(this::mapLocation).toList();
    }

    @Transactional
    public java.util.Map<String, Object> createFulfilmentLocation(
            Long cityId, Long zoneId, String name, String locationTypeStr,
            String addressLine1, String postalCode, Double latitude, Double longitude,
            String contactPerson, String contactPhone) {
        if (locationRepository == null) {
            throw new IllegalStateException("Fulfilment location repository unavailable.");
        }
        FreshCity city = cityRepository.findById(cityId)
                .orElseThrow(() -> new IllegalArgumentException("City not found: " + cityId));
        FreshServiceZone zone = zoneId != null
                ? zoneRepository.findById(zoneId).orElseThrow(() -> new IllegalArgumentException("ServiceZone not found: " + zoneId))
                : null;
        com.manacommunity.api.fresh.city.model.FulfilmentLocationType locType = locationTypeStr != null
                ? com.manacommunity.api.fresh.city.model.FulfilmentLocationType.valueOf(locationTypeStr.toUpperCase())
                : com.manacommunity.api.fresh.city.model.FulfilmentLocationType.MANA_HUB;

        var loc = locationRepository.save(com.manacommunity.api.fresh.city.model.FreshFulfilmentLocation.builder()
                .city(city)
                .zone(zone)
                .name(name)
                .locationType(locType)
                .addressLine1(addressLine1)
                .postalCode(postalCode)
                .latitude(latitude)
                .longitude(longitude)
                .contactPerson(contactPerson)
                .contactPhone(contactPhone)
                .isActive(true)
                .build());
        return mapLocation(loc);
    }

    @Transactional
    public List<String> addPostalCodesToZone(Long zoneId, List<String> postalCodes) {
        FreshServiceZone zone = zoneRepository.findById(zoneId)
                .orElseThrow(() -> new IllegalArgumentException("ServiceZone not found: " + zoneId));
        List<String> added = new java.util.ArrayList<>();
        if (postalCodes == null) return added;
        Set<String> existing = zone.getPostalCodes().stream()
                .map(FreshServiceZonePostalCode::getPostalCode)
                .collect(Collectors.toSet());
        for (String code : postalCodes) {
            if (code == null || code.isBlank()) continue;
            String clean = code.trim();
            if (existing.contains(clean)) continue;
            FreshServiceZonePostalCode entry = postalCodeRepository.save(FreshServiceZonePostalCode.builder()
                    .zone(zone)
                    .postalCode(clean)
                    .build());
            zone.getPostalCodes().add(entry);
            existing.add(clean);
            added.add(clean);
        }
        return added;
    }

    private java.util.Map<String, Object> mapLocation(com.manacommunity.api.fresh.city.model.FreshFulfilmentLocation l) {
        java.util.Map<String, Object> m = new java.util.LinkedHashMap<>();
        m.put("id", l.getId());
        m.put("name", l.getName());
        m.put("locationType", l.getLocationType() != null ? l.getLocationType().name() : null);
        m.put("cityId", l.getCity() != null ? l.getCity().getId() : null);
        m.put("cityName", l.getCity() != null ? l.getCity().getName() : null);
        m.put("zoneId", l.getZone() != null ? l.getZone().getId() : null);
        m.put("zoneName", l.getZone() != null ? l.getZone().getName() : null);
        m.put("addressLine1", l.getAddressLine1());
        m.put("postalCode", l.getPostalCode());
        m.put("latitude", l.getLatitude());
        m.put("longitude", l.getLongitude());
        m.put("contactPerson", l.getContactPerson());
        m.put("contactPhone", l.getContactPhone());
        m.put("isActive", l.getIsActive());
        return m;
    }

    @Transactional
    public void assignVendorServiceZones(Long vendorId, List<Long> serviceZoneIds) {
        if (vendorRepository == null || vendorServiceZoneRepository == null) return;
        var vendor = vendorRepository.findById(vendorId)
                .orElseThrow(() -> new IllegalArgumentException("Vendor not found: " + vendorId));
        for (Long zoneId : serviceZoneIds) {
            if (vendorServiceZoneRepository.findByVendorIdAndServiceZoneId(vendorId, zoneId).isPresent()) continue;
            var zone = zoneRepository.findById(zoneId)
                    .orElseThrow(() -> new IllegalArgumentException("ServiceZone not found: " + zoneId));
            vendorServiceZoneRepository.save(com.manacommunity.api.fresh.vendor.model.FreshVendorServiceZone.builder()
                    .vendor(vendor)
                    .serviceZone(zone)
                    .isActive(true)
                    .build());
        }
    }

    private ServiceabilityResolutionDto buildResolution(FreshServiceZone z,
                                                        com.manacommunity.api.fresh.city.model.FreshSector sector,
                                                        String postalCode, String message) {
        FreshCity city = z.getCity();
        List<String> payments = city.getAllowedPaymentMethods() != null
                ? java.util.Arrays.asList(city.getAllowedPaymentMethods().split(","))
                : List.of("WALLET", "UPI", "CARD", "COD");
        return ServiceabilityResolutionDto.builder()
                .isServiceable(true)
                .cityId(city.getId())
                .cityCode(city.getCode())
                .cityName(city.getName())
                .serviceZoneId(z.getId())
                .zoneCode(z.getCode())
                .zoneName(z.getName())
                .sectorId(sector != null ? sector.getId() : null)
                .sectorName(sector != null ? sector.getName() : null)
                .postalCode(postalCode)
                .operatingHours(city.getOperatingHours())
                .cutoffTime(z.getDeliveryCutoffTime() != null ? z.getDeliveryCutoffTime() : city.getDefaultCutoffTime())
                .allowedPaymentMethods(payments)
                .minOrderAmount(z.getMinOrderAmount())
                .deliveryFee(z.getDeliveryFee())
                .freeDeliveryAbove(z.getFreeDeliveryAbove())
                .estimatedDeliveryMinutes(z.getEstimatedDeliveryMinutes())
                .message(message)
                .build();
    }

    private CityDto mapCityToDto(FreshCity city) {
        List<ServiceZoneDto> zones = city.getServiceZones().stream()
                .filter(z -> Boolean.TRUE.equals(z.getIsActive()))
                .map(this::mapZoneToDto)
                .collect(Collectors.toList());

        return CityDto.builder()
                .id(city.getId())
                .code(city.getCode())
                .name(city.getName())
                .state(city.getState())
                .country(city.getCountry())
                .timezone(city.getTimezone())
                .operatingHours(city.getOperatingHours())
                .defaultCutoffTime(city.getDefaultCutoffTime())
                .allowedPaymentMethods(city.getAllowedPaymentMethods() != null
                        ? java.util.Arrays.asList(city.getAllowedPaymentMethods().split(","))
                        : List.of("WALLET", "UPI"))
                .isActive(city.getIsActive())
                .serviceZones(zones)
                .build();
    }

    private ServiceZoneDto mapZoneToDto(FreshServiceZone zone) {
        List<String> postals = zone.getPostalCodes().stream()
                .map(FreshServiceZonePostalCode::getPostalCode)
                .collect(Collectors.toList());

        return ServiceZoneDto.builder()
                .id(zone.getId())
                .cityId(zone.getCity() != null ? zone.getCity().getId() : null)
                .cityName(zone.getCity() != null ? zone.getCity().getName() : null)
                .name(zone.getName())
                .code(zone.getCode())
                .isActive(zone.getIsActive())
                .deliveryCutoffTime(zone.getDeliveryCutoffTime())
                .polygon(zone.getPolygon())
                .minOrderAmount(zone.getMinOrderAmount())
                .deliveryFee(zone.getDeliveryFee())
                .freeDeliveryAbove(zone.getFreeDeliveryAbove())
                .estimatedDeliveryMinutes(zone.getEstimatedDeliveryMinutes())
                .postalCodes(postals)
                .build();
    }
}
