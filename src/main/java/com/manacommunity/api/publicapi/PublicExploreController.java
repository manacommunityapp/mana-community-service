package com.manacommunity.api.publicapi;

import com.manacommunity.api.exception.ManaCommunityException;
import com.manacommunity.api.geospatial.engine.GeodesicDistanceCalculator;
import com.manacommunity.api.model.Community;
import com.manacommunity.api.repository.CommunityRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

/**
 * Public, unauthenticated discovery endpoint powering /explore and My Mana discovery.
 * Returns only non-sensitive active public community metadata (no emails, phones, or invite codes).
 */
@RestController
@RequestMapping("/api/public/v1/explore")
@RequiredArgsConstructor
public class PublicExploreController {

    private static final double MAX_RADIUS_KM = 100;
    private static final Set<String> EXCLUDED_PUBLIC_SUBTYPES = Set.of(
            "PRIVATE", "DRAFT", "UNPUBLISHED", "INTERNAL", "INVITE_ONLY", "HIDDEN", "ARCHIVED", "EXPIRED"
    );

    private final CommunityRepository communityRepository;
    private final GeodesicDistanceCalculator distanceCalculator;

    @Value("${explore.public.base-url:https://manacommunity.app}")
    private String publicBaseUrl;

    @GetMapping
    @Transactional(readOnly = true)
    public ResponseEntity<Map<String, Object>> explore(
            @RequestParam(required = false) String q,
            @RequestParam(required = false) String city,
            @RequestParam(required = false) String area,
            @RequestParam(required = false) String type) {
        String qLower = norm(q);
        String cityLower = norm(city);
        String areaLower = norm(area);
        String typeUpper = type == null ? "" : type.trim().toUpperCase(Locale.ROOT);

        List<Map<String, Object>> results = new ArrayList<>();

        for (Community c : communityRepository.findAll()) {
            if (!isPubliclyDiscoverable(c)) continue;
            if (!cityLower.isEmpty() && !contains(c.getCity(), cityLower)) continue;
            if (!areaLower.isEmpty() && !contains(c.getArea(), areaLower)) continue;
            String module = mapModule(c.getType());
            if (!typeUpper.isEmpty() && !typeUpper.equalsIgnoreCase(module)) continue;
            if (!qLower.isEmpty()
                    && !contains(c.getName(), qLower)
                    && !contains(c.getCity(), qLower)
                    && !contains(c.getArea(), qLower)
                    && !contains(c.getType(), qLower)) {
                continue;
            }
            results.add(toListing(c, module));
        }
        return ResponseEntity.ok(toBody(results));
    }

    /**
     * Active communities within {@code radiusKm} of a point, nearest first. A community that has
     * not set its position is left out, because its distance is unknown.
     */
    @GetMapping("/nearby")
    @Transactional(readOnly = true)
    public ResponseEntity<Map<String, Object>> nearby(
            @RequestParam double lat,
            @RequestParam double lng,
            @RequestParam(defaultValue = "15") double radiusKm,
            @RequestParam(required = false) String type) {
        // Written so that NaN is refused too.
        if (!(Math.abs(lat) <= 90 && Math.abs(lng) <= 180)) {
            throw new ManaCommunityException("The location is not valid.", HttpStatus.BAD_REQUEST, "INVALID_LOCATION");
        }
        if (!(radiusKm > 0 && radiusKm <= MAX_RADIUS_KM)) {
            throw new ManaCommunityException("Choose a distance of up to 100 km.", HttpStatus.BAD_REQUEST, "INVALID_RADIUS");
        }
        String typeWanted = type == null ? "" : type.trim();

        record Nearby(Community community, String module, double meters) {}
        List<Map<String, Object>> results = communityRepository.findAll().stream()
                .filter(PublicExploreController::isPubliclyDiscoverable)
                .filter(c -> c.getLatitude() != null && c.getLongitude() != null)
                .map(c -> new Nearby(c, mapModule(c.getType()),
                        distanceCalculator.calculateDistanceMeters(lat, lng, c.getLatitude(), c.getLongitude())))
                .filter(n -> n.meters() <= radiusKm * 1000)
                .filter(n -> typeWanted.isEmpty() || typeWanted.equalsIgnoreCase(n.module()))
                .sorted(Comparator.comparingDouble(Nearby::meters))
                .map(n -> toListing(n.community(), n.module()))
                .toList();
        return ResponseEntity.ok(toBody(results));
    }

    @GetMapping("/listings/{id}")
    @Transactional(readOnly = true)
    public ResponseEntity<Map<String, Object>> getListing(@PathVariable Long id) {
        return communityRepository.findById(id)
                .filter(PublicExploreController::isPubliclyDiscoverable)
                .map(c -> ResponseEntity.ok(toListing(c, mapModule(c.getType()))))
                .orElseGet(() -> ResponseEntity.notFound().build());
    }

    @GetMapping("/categories")
    @Transactional(readOnly = true)
    public ResponseEntity<Map<String, Long>> categories() {
        Map<String, Long> counts = new LinkedHashMap<>();
        for (Community c : communityRepository.findAll()) {
            if (!isPubliclyDiscoverable(c)) continue;
            counts.merge(mapModule(c.getType()), 1L, Long::sum);
        }
        return ResponseEntity.ok(counts);
    }

    @GetMapping(value = "/sitemap.xml", produces = MediaType.APPLICATION_XML_VALUE)
    @Transactional(readOnly = true)
    public ResponseEntity<String> sitemap() {
        String base = publicBaseUrl.endsWith("/")
                ? publicBaseUrl.substring(0, publicBaseUrl.length() - 1)
                : publicBaseUrl;
        StringBuilder xml = new StringBuilder(1024);
        xml.append("<?xml version=\"1.0\" encoding=\"UTF-8\"?>\n");
        xml.append("<urlset xmlns=\"http://www.sitemaps.org/schemas/sitemap/0.9\">\n");
        appendUrl(xml, base + "/explore");
        appendUrl(xml, base + "/explore/hyderabad");
        for (Community c : communityRepository.findAll()) {
            if (!isPubliclyDiscoverable(c) || c.getId() == null) continue;
            appendUrl(xml, base + "/explore/listing/" + c.getId());
        }
        xml.append("</urlset>\n");
        return ResponseEntity.ok().contentType(MediaType.APPLICATION_XML).body(xml.toString());
    }

    private static boolean isPubliclyDiscoverable(Community c) {
        if (c == null || Boolean.FALSE.equals(c.getActive())) {
            return false;
        }
        if (c.getOrganization() != null && Boolean.FALSE.equals(c.getOrganization().getActive())) {
            return false;
        }
        if (c.getSubtype() != null && EXCLUDED_PUBLIC_SUBTYPES.contains(c.getSubtype().trim().toUpperCase(Locale.ROOT))) {
            return false;
        }
        return true;
    }

    private static void appendUrl(StringBuilder xml, String loc) {
        xml.append("  <url><loc>").append(escapeXml(loc)).append("</loc></url>\n");
    }

    private static String escapeXml(String value) {
        return value.replace("&", "&amp;")
                .replace("<", "&lt;")
                .replace(">", "&gt;")
                .replace("\"", "&quot;")
                .replace("'", "&apos;");
    }

    private static Map<String, Object> toBody(List<Map<String, Object>> results) {
        Map<String, Integer> byModule = new LinkedHashMap<>();
        for (Map<String, Object> item : results) {
            byModule.merge((String) item.get("module"), 1, Integer::sum);
        }
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("results", results);
        body.put("total", results.size());
        body.put("facets", Map.of("byModule", byModule));
        return body;
    }

    private static Map<String, Object> toListing(Community c, String module) {
        List<String> tags = new ArrayList<>();
        if (c.getType() != null && !c.getType().isBlank()) tags.add(c.getType());
        if (c.getCity() != null && !c.getCity().isBlank()) tags.add(c.getCity());
        if (c.getArea() != null && !c.getArea().isBlank()) tags.add(c.getArea());

        String subtitle = joinNonBlank(c.getArea(), c.getCity(), c.getState());
        Map<String, Object> item = new LinkedHashMap<>();
        item.put("id", String.valueOf(c.getId()));
        item.put("communityId", c.getId());
        item.put("module", module);
        item.put("title", c.getName());
        item.put("subtitle", subtitle.isEmpty() ? null : subtitle);
        item.put("description", "Active " + friendlyType(c.getType()) + (subtitle.isEmpty() ? "" : " in " + subtitle) + ".");
        item.put("imageUrl", null);
        item.put("tags", tags);
        return item;
    }

    private static String mapModule(String type) {
        if (type == null) return "EVENT";
        String upper = type.trim().toUpperCase(Locale.ROOT);
        if (upper.contains("SPORT")) return "SPORTS";
        if (upper.contains("VENDOR") || upper.contains("MARKET")) return "MARKETPLACE";
        if (upper.contains("FRESH") || upper.contains("FOOD")) return "FRESH_PRODUCT";
        if (upper.contains("SERVICE")) return "SERVICE";
        return "EVENT";
    }

    private static String friendlyType(String type) {
        if (type == null || type.isBlank()) return "Mana community";
        return type.trim().toLowerCase(Locale.ROOT).replace('_', ' ');
    }

    private static String norm(String value) {
        return value == null ? "" : value.trim().toLowerCase(Locale.ROOT);
    }

    private static boolean contains(String haystack, String needleLower) {
        return haystack != null && haystack.toLowerCase(Locale.ROOT).contains(needleLower);
    }

    private static String joinNonBlank(String... parts) {
        List<String> out = new ArrayList<>();
        for (String p : parts) {
            if (p != null && !p.isBlank()) out.add(p.trim());
        }
        return String.join(", ", out);
    }
}
