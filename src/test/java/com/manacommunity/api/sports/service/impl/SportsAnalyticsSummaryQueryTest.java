package com.manacommunity.api.sports.service.impl;

import com.manacommunity.api.sports.dto.SportsAnalyticsResponse.AnalyticsSummaryPayload;
import com.manacommunity.api.sports.dto.SportsAnalyticsResponse.RegistrationPage;
import com.manacommunity.api.sports.dto.SportsAnalyticsResponse.RegistrationPageQuery;
import com.manacommunity.api.support.BaseRepositoryTest;
import jakarta.persistence.EntityManager;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.test.util.ReflectionTestUtils;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Executes the Phase 2 aggregate/pagination queries against the H2 (PostgreSQL-mode)
 * test database so invalid HQL or unsupported SQL functions fail the build even when
 * the slice controller tests mock the service.
 */
class SportsAnalyticsSummaryQueryTest extends BaseRepositoryTest {

    @Autowired
    private EntityManager em;

    private SportsAnalyticsServiceImpl service;

    @BeforeEach
    void setUp() {
        service = new SportsAnalyticsServiceImpl(null, null, null, null, null, null, null, null);
        ReflectionTestUtils.setField(service, "em", em);
    }

    @Test
    @DisplayName("summary aggregates execute with no filters")
    void summaryAggregates_noFilters() {
        AnalyticsSummaryPayload summary = service.getAnalyticsSummary(null, null, null, null, null, null);

        assertNotNull(summary);
        assertNotNull(summary.registrationAggregates());
        assertEquals(0, summary.registrationAggregates().totalRegistrations());
        assertEquals(0, summary.registrationAggregates().uniqueParticipants());
        assertTrue(summary.registrationAggregates().sports().isEmpty());
    }

    @Test
    @DisplayName("summary aggregates execute with sport, tournament, year and time range filters")
    void summaryAggregates_withFilters() {
        AnalyticsSummaryPayload summary = service.getAnalyticsSummary(
                null, null, "Badminton", 42L, 2026, "LAST_30_DAYS");

        assertNotNull(summary);
        assertEquals(0, summary.totalEvents());
        assertEquals(0, summary.registrationAggregates().events().size());
        assertEquals(4, summary.registrationAggregates().ageGroups().size());
    }

    @Test
    @DisplayName("registrations page executes with every filter and sort")
    void registrationPage_withEveryFilter() {
        RegistrationPageQuery query = new RegistrationPageQuery(
                11L, 42L, "Badminton", List.of("CONFIRMED", "PENDING"), "asha", "name", "asc", 2, 25,
                2026, "LAST_30_DAYS");

        RegistrationPage page = service.getRegistrationPage(null, null, query);

        assertNotNull(page);
        assertNotNull(page.meta());
        assertEquals(2, page.meta().page());
        assertEquals(25, page.meta().size());
        assertEquals(0, page.meta().totalElements());
        assertEquals(0, page.meta().totalPages());
        assertFalse(page.meta().hasNext());
        assertTrue(page.content().isEmpty());
    }

    @Test
    @DisplayName("registrations page treats an empty status list as all statuses")
    void registrationPage_allStatuses() {
        RegistrationPageQuery query = new RegistrationPageQuery(
                null, null, null, List.of(), null, "registeredAt", "desc", 1, 10, null, null);

        RegistrationPage page = service.getRegistrationPage(null, null, query);

        assertEquals(1, page.meta().page());
        assertEquals(10, page.meta().size());
        assertEquals(0, page.meta().totalElements());
    }
}
