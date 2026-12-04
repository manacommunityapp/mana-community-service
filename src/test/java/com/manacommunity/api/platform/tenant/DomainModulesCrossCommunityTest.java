package com.manacommunity.api.platform.tenant;

import com.manacommunity.api.access.entity.AccessCard;
import com.manacommunity.api.access.repository.AccessCardRepository;
import com.manacommunity.api.amenity.entity.BookingWaitlist;
import com.manacommunity.api.amenity.entity.Facility;
import com.manacommunity.api.amenity.repository.BookingWaitlistRepository;
import com.manacommunity.api.amenity.repository.FacilityRepository;
import com.manacommunity.api.parcel.entity.ParcelRecord;
import com.manacommunity.api.parcel.repository.ParcelRecordRepository;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.SpringBootConfiguration;
import org.springframework.boot.autoconfigure.EnableAutoConfiguration;
import org.springframework.boot.autoconfigure.domain.EntityScan;
import org.springframework.boot.test.autoconfigure.jdbc.AutoConfigureTestDatabase;
import org.springframework.boot.test.autoconfigure.orm.jpa.DataJpaTest;
import org.springframework.boot.test.autoconfigure.orm.jpa.TestEntityManager;
import org.springframework.data.jpa.repository.config.EnableJpaRepositories;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.ContextConfiguration;
import org.springframework.test.context.TestPropertySource;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Expands cross-community repository isolation verification beyond flats and payment orders
 * into Amenity facilities/waitlists, Parcel gate logs, and RFID Access cards.
 */
@DataJpaTest
@ActiveProfiles("test")
@AutoConfigureTestDatabase(replace = AutoConfigureTestDatabase.Replace.NONE)
@ContextConfiguration(classes = DomainModulesCrossCommunityTest.ScopedJpaConfig.class)
@TestPropertySource(properties = {
        "spring.datasource.url=jdbc:h2:mem:tenant_domains_db;DB_CLOSE_DELAY=-1;MODE=PostgreSQL;NON_KEYWORDS=VALUE"
})
class DomainModulesCrossCommunityTest extends CrossCommunityTestBase {

    @SpringBootConfiguration
    @EnableAutoConfiguration
    @EntityScan(basePackages = {
            "com.manacommunity.api.amenity.entity",
            "com.manacommunity.api.parcel.entity",
            "com.manacommunity.api.access.entity"
    })
    @EnableJpaRepositories(basePackages = {
            "com.manacommunity.api.amenity.repository",
            "com.manacommunity.api.parcel.repository",
            "com.manacommunity.api.access.repository"
    })
    static class ScopedJpaConfig {}

    @Autowired
    private FacilityRepository facilityRepository;

    @Autowired
    private BookingWaitlistRepository bookingWaitlistRepository;

    @Autowired
    private ParcelRecordRepository parcelRecordRepository;

    @Autowired
    private AccessCardRepository accessCardRepository;

    @Autowired
    private TestEntityManager em;

    @Test
    @DisplayName("Amenity facilities, waitlists, parcel gate logs, and access cards in Community A are invisible to Community B")
    void communityB_cannotSee_communityA_domainRecords() {
        Facility facilityA = Facility.builder()
                .communityId(COMMUNITY_A)
                .facilityCode("CLUB-POOL-A")
                .name("Community A Pool")
                .facilityType("SWIMMING_POOL")
                .active(true)
                .build();
        em.persist(facilityA);
        em.flush();

        BookingWaitlist waitlistA = BookingWaitlist.builder()
                .slotId(500L)
                .facilityId(facilityA.getId())
                .communityId(COMMUNITY_A)
                .residentId(1001L)
                .flatNo("A-101")
                .position(1)
                .status("WAITING")
                .build();
        em.persist(waitlistA);

        ParcelRecord parcelA = ParcelRecord.builder()
                .communityId(COMMUNITY_A)
                .flatNo("A-101")
                .residentUserId(1001L)
                .courierName("BlueDart")
                .trackingNumber("BD-TRACK-9001")
                .status("AWAITING_PICKUP")
                .build();
        em.persist(parcelA);

        AccessCard cardA = AccessCard.builder()
                .communityId(COMMUNITY_A)
                .userId(1001L)
                .flatNo("A-101")
                .cardNumber("RFID-A-0001")
                .cardType("RFID")
                .status("ACTIVE")
                .build();
        em.persist(cardA);

        em.flush();

        setTenantContext(COMMUNITY_A);
        assertThat(facilityRepository.findByCommunityIdAndActiveTrue(COMMUNITY_A)).hasSize(1);
        assertThat(parcelRecordRepository.findByCommunityIdOrderByCreatedAtDesc(COMMUNITY_A)).hasSize(1);
        assertThat(accessCardRepository.findByCommunityIdOrderByCreatedAtDesc(COMMUNITY_A)).hasSize(1);

        setTenantContext(COMMUNITY_B);
        assertCommunityBCannotSeeA();
    }

    @Override
    protected void assertCommunityBCannotSeeA() {
        assertThat(facilityRepository.findByCommunityIdAndActiveTrue(COMMUNITY_B)).isEmpty();
        assertThat(facilityRepository.findByCommunityIdAndFacilityCode(COMMUNITY_B, "CLUB-POOL-A")).isEmpty();
        assertThat(bookingWaitlistRepository.findBySlotIdAndStatusOrderByPositionAsc(500L, "WAITING"))
                .allMatch(w -> COMMUNITY_A.equals(w.getCommunityId()));
        assertThat(parcelRecordRepository.findByCommunityIdOrderByCreatedAtDesc(COMMUNITY_B)).isEmpty();
        assertThat(parcelRecordRepository.findByCommunityIdAndFlatNoAndStatusOrderByCreatedAtDesc(
                COMMUNITY_B, "A-101", "AWAITING_PICKUP")).isEmpty();
        assertThat(accessCardRepository.findByCommunityIdOrderByCreatedAtDesc(COMMUNITY_B)).isEmpty();
        assertThat(accessCardRepository.findByCommunityIdAndUserIdOrderByCreatedAtDesc(
                COMMUNITY_B, 1001L)).isEmpty();
    }
}
