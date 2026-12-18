package com.manacommunity.api.repository;

import com.manacommunity.api.model.JewelleryEnquiry;
import com.manacommunity.api.model.JewelleryVendorProfile;
import com.manacommunity.api.user.model.AppUser;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;
import java.util.Optional;

public interface JewelleryEnquiryRepository extends JpaRepository<JewelleryEnquiry, Long> {

    List<JewelleryEnquiry> findByUserOrderByCreatedAtDesc(AppUser user);

    List<JewelleryEnquiry> findByVendorOrderByCreatedAtDesc(JewelleryVendorProfile vendor);

    Optional<JewelleryEnquiry> findByIdAndVendor(Long id, JewelleryVendorProfile vendor);
}
