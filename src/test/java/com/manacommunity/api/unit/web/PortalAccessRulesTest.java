package com.manacommunity.api.unit.web;

import com.manacommunity.api.access.controller.AccessCardController;
import com.manacommunity.api.parcel.controller.ParcelController;
import com.manacommunity.api.sportsops.controller.MerchandiseController;
import com.manacommunity.api.sportsops.controller.SponsorController;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.security.access.prepost.PreAuthorize;

import java.util.Arrays;

import static org.assertj.core.api.Assertions.assertThat;

@DisplayName("Rules for a portal's staff name the role those staff really have")
class PortalAccessRulesTest {

    @Test
    void guardDeskIncludesSecurityGuards() {
        for (Class<?> controller : new Class<?>[]{AccessCardController.class, ParcelController.class}) {
            var guardRules = Arrays.stream(controller.getDeclaredMethods())
                    .map(m -> m.getAnnotation(PreAuthorize.class))
                    .filter(rule -> rule != null && rule.value().contains("'GUARD'"))
                    .map(PreAuthorize::value).toList();
            assertThat(guardRules).isNotEmpty().allMatch(rule -> rule.contains("'SECURITY_GUARD'"));
        }
    }

    @Test
    void sportsAdminsRunSponsorsAndMerchandise() {
        for (Class<?> controller : new Class<?>[]{SponsorController.class, MerchandiseController.class}) {
            var adminRules = Arrays.stream(controller.getDeclaredMethods())
                    .map(m -> m.getAnnotation(PreAuthorize.class))
                    .filter(rule -> rule != null && rule.value().contains("'FACILITY_MANAGER'"))
                    .map(PreAuthorize::value).toList();
            assertThat(adminRules).isNotEmpty().allMatch(rule -> rule.contains("'SPORTS_ADMIN'"));
        }
    }
}
