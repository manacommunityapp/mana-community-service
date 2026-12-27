package com.manacommunity.api.platform.mymana;

import com.manacommunity.api.exception.ResourceNotFoundException;
import com.manacommunity.api.user.security.UserPrincipal;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.bind.annotation.*;

import java.math.BigDecimal;
import java.util.List;
import java.util.Locale;

/**
 * Ownership-scoped personal address book usable by both standalone users and
 * residential community members (supports house, villa, apartment, office, hostel, pickup).
 */
@RestController
@RequestMapping("/api/v1/me/addresses")
@PreAuthorize("isAuthenticated()")
@RequiredArgsConstructor
public class UserAddressController {

    private final UserAddressRepository addressRepository;

    public record AddressRequest(
            @Size(max = 40) String label,
            @Size(max = 32) String addressType,
            @NotBlank @Size(max = 255) String addressLine1,
            @Size(max = 255) String addressLine2,
            @Size(max = 150) String landmark,
            @Size(max = 120) String area,
            @NotBlank @Size(max = 100) String city,
            @NotBlank @Size(max = 100) String state,
            @NotBlank @Pattern(regexp = "\\d{6}", message = "Pincode must be 6 digits") String pincode,
            BigDecimal latitude,
            BigDecimal longitude,
            Boolean isDefault
    ) {}

    @GetMapping
    public List<UserAddress> listMine(@AuthenticationPrincipal UserPrincipal principal) {
        return addressRepository.findByUserIdOrderByIsDefaultDescCreatedAtDesc(principal.getUserId());
    }

    @PostMapping
    @Transactional
    public ResponseEntity<UserAddress> create(
            @Valid @RequestBody AddressRequest req,
            @AuthenticationPrincipal UserPrincipal principal) {
        Long userId = principal.getUserId();
        boolean makeDefault = Boolean.TRUE.equals(req.isDefault());
        if (makeDefault) {
            addressRepository.clearDefaults(userId);
        }
        UserAddress address = UserAddress.builder()
                .userId(userId)
                .label(normalizeLabel(req.label()))
                .addressType(parseType(req.addressType()))
                .addressLine1(req.addressLine1().trim())
                .addressLine2(trimToNull(req.addressLine2()))
                .landmark(trimToNull(req.landmark()))
                .area(trimToNull(req.area()))
                .city(req.city().trim())
                .state(req.state().trim())
                .pincode(req.pincode().trim())
                .latitude(req.latitude())
                .longitude(req.longitude())
                .isDefault(makeDefault)
                .build();
        return ResponseEntity.status(HttpStatus.CREATED).body(addressRepository.save(address));
    }

    @PutMapping("/{addressId}/default")
    @Transactional
    public UserAddress setDefault(
            @PathVariable Long addressId,
            @AuthenticationPrincipal UserPrincipal principal) {
        Long userId = principal.getUserId();
        UserAddress address = addressRepository.findByIdAndUserId(addressId, userId)
                .orElseThrow(() -> new ResourceNotFoundException("UserAddress", addressId));
        addressRepository.clearDefaults(userId);
        address.setIsDefault(true);
        return addressRepository.save(address);
    }

    @DeleteMapping("/{addressId}")
    @Transactional
    public ResponseEntity<Void> delete(
            @PathVariable Long addressId,
            @AuthenticationPrincipal UserPrincipal principal) {
        UserAddress address = addressRepository.findByIdAndUserId(addressId, principal.getUserId())
                .orElseThrow(() -> new ResourceNotFoundException("UserAddress", addressId));
        addressRepository.delete(address);
        return ResponseEntity.noContent().build();
    }

    private static String normalizeLabel(String raw) {
        return (raw == null || raw.isBlank()) ? "HOME" : raw.trim().toUpperCase(Locale.ROOT);
    }

    private static UserAddress.AddressType parseType(String raw) {
        if (raw == null || raw.isBlank()) return UserAddress.AddressType.INDEPENDENT_HOUSE;
        try {
            return UserAddress.AddressType.valueOf(raw.trim().toUpperCase(Locale.ROOT));
        } catch (IllegalArgumentException ex) {
            throw new IllegalArgumentException("Unsupported addressType: " + raw);
        }
    }

    private static String trimToNull(String value) {
        return (value == null || value.isBlank()) ? null : value.trim();
    }
}
