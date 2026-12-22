package com.manacommunity.api.user.dto;

import com.manacommunity.api.fresh.vendor.dto.VendorStaffDto;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.util.List;

@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class WorkforceAccessDto {
    private Long userId;
    private boolean hasDriverProfile;
    private boolean hasTechnicianProfile;
    private boolean hasDoctorProfile;
    private List<VendorStaffDto> freshVendorMemberships;
    private List<String> derivedCapabilities;
}
