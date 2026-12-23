package com.manacommunity.api.watchlist.service;

import com.manacommunity.api.watchlist.dto.WatchlistRequest;
import com.manacommunity.api.watchlist.entity.WatchlistEntry;
import com.manacommunity.api.watchlist.repository.WatchlistRepository;
import com.manacommunity.api.user.model.AppUser;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import java.util.List;

@Service
@RequiredArgsConstructor
public class WatchlistService {

    private final WatchlistRepository watchlistRepository;

    public List<WatchlistEntry> getWatchlist(AppUser user) {
        return watchlistRepository.findByCommunityIdAndStatusNot(user.getCommunity().getId(), "REMOVED");
    }

    /**
     * Active entries matching a vehicle number, phone or name (guard lookups). Vehicle numbers and phones
     * are compared without spaces, dashes and case; a name matches on any part.
     */
    public List<WatchlistEntry> check(AppUser user, String query) {
        String q = query == null ? "" : query.trim();
        if (q.length() < 3) throw new IllegalArgumentException("Enter at least 3 characters to check.");
        String key = q.replaceAll("[^0-9A-Za-z]", "").toUpperCase(java.util.Locale.ROOT);
        String digits = q.replaceAll("[^0-9]", "");
        String lower = q.toLowerCase(java.util.Locale.ROOT);
        return getWatchlist(user).stream()
                .filter(e -> "ACTIVE".equalsIgnoreCase(e.getStatus()))
                .filter(e -> (e.getVehicleNumber() != null && !key.isEmpty()
                                && e.getVehicleNumber().replaceAll("[^0-9A-Za-z]", "").toUpperCase(java.util.Locale.ROOT).equals(key))
                        || (e.getPhone() != null && digits.length() >= 10
                                && e.getPhone().replaceAll("[^0-9]", "").endsWith(digits.substring(digits.length() - 10)))
                        || (e.getName() != null && e.getName().toLowerCase(java.util.Locale.ROOT).contains(lower)))
                .toList();
    }

    public WatchlistEntry add(WatchlistRequest req, AppUser user) {
        return watchlistRepository.save(WatchlistEntry.builder()
                .community(user.getCommunity())
                .addedBy(user)
                .name(req.getName())
                .phone(req.getPhone())
                .vehicleNumber(req.getVehicleNumber())
                .photo(req.getPhoto())
                .reason(req.getReason())
                .category(req.getCategory() != null ? req.getCategory() : "SUSPICIOUS")
                .notes(req.getNotes())
                .status("ACTIVE")
                .build());
    }

    public WatchlistEntry update(Long id, WatchlistRequest req, AppUser user) {
        WatchlistEntry entry = entryOfOwnCommunity(id, user);
        entry.setName(req.getName());
        entry.setPhone(req.getPhone());
        entry.setVehicleNumber(req.getVehicleNumber());
        if (req.getPhoto() != null) entry.setPhoto(req.getPhoto());
        entry.setReason(req.getReason());
        if (req.getCategory() != null) entry.setCategory(req.getCategory());
        entry.setNotes(req.getNotes());
        return watchlistRepository.save(entry);
    }

    public WatchlistEntry updateStatus(Long id, String status, AppUser user) {
        WatchlistEntry entry = entryOfOwnCommunity(id, user);
        entry.setStatus(status);
        return watchlistRepository.save(entry);
    }

    private WatchlistEntry entryOfOwnCommunity(Long id, AppUser user) {
        WatchlistEntry entry = watchlistRepository.findById(id)
                .orElseThrow(() -> new RuntimeException("Watchlist entry not found"));
        boolean sameCommunity = entry.getCommunity() != null && user.getCommunity() != null
                && entry.getCommunity().getId().equals(user.getCommunity().getId());
        if (!sameCommunity && !user.hasRole(com.manacommunity.api.constants.PermissionConstants.ROLE_SUPER_ADMIN)) {
            throw new org.springframework.security.access.AccessDeniedException(
                    "That entry belongs to another community");
        }
        return entry;
    }
}
