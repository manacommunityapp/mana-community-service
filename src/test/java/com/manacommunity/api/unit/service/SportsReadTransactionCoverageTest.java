package com.manacommunity.api.unit.service;

import com.manacommunity.api.sports.controller.SportsController;
import com.manacommunity.api.sports.controller.SportsTournamentController;
import com.manacommunity.api.sports.controller.SportsTournamentSchedulerController;
import com.manacommunity.api.sports.controller.SportsVenueController;
import com.manacommunity.api.sports.service.impl.SportsTournamentServiceImpl;
import com.manacommunity.api.sports.service.impl.SportsVenueServiceImpl;
import com.manacommunity.api.user.security.UserPrincipal;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.transaction.annotation.Transactional;

import java.lang.reflect.Method;

import static org.assertj.core.api.Assertions.assertThat;

@DisplayName("Sports Read Endpoint Transaction Coverage Test (open-in-view=false)")
class SportsReadTransactionCoverageTest {

    private static void assertReadTransactional(Class<?> type, String methodName, Class<?>... params) throws Exception {
        Method m = type.getMethod(methodName, params);
        Transactional tx = m.getAnnotation(Transactional.class);
        assertThat(tx)
                .withFailMessage("%s.%s must declare @Transactional(readOnly = true)", type.getSimpleName(), methodName)
                .isNotNull();
        assertThat(tx.readOnly())
                .withFailMessage("%s.%s @Transactional must have readOnly = true", type.getSimpleName(), methodName)
                .isTrue();
    }

    @Test
    @DisplayName("Tournament, Venue, and Sports Event read endpoints stay inside a read-only transaction")
    void readEndpointsDeclareReadOnlyTransactions() throws Exception {
        assertReadTransactional(SportsTournamentController.class, "getAllTournaments", UserPrincipal.class);
        assertReadTransactional(SportsTournamentController.class, "getCommunityTournaments", String.class, String.class, UserPrincipal.class);
        assertReadTransactional(SportsTournamentController.class, "getTournamentById", Long.class);
        assertReadTransactional(SportsTournamentServiceImpl.class, "getAllTournaments");
        assertReadTransactional(SportsTournamentServiceImpl.class, "getCommunityTournaments", Long.class);
        assertReadTransactional(SportsTournamentServiceImpl.class, "getTournamentById", Long.class);

        assertReadTransactional(SportsVenueController.class, "getVenues", UserPrincipal.class);
        assertReadTransactional(SportsVenueController.class, "getVenueById", Long.class, UserPrincipal.class);
        assertReadTransactional(SportsVenueServiceImpl.class, "getVenuesByCommunityId", Long.class);
        assertReadTransactional(SportsVenueServiceImpl.class, "getAllVenues");
        assertReadTransactional(SportsVenueServiceImpl.class, "getVenueById", Long.class);
        assertReadTransactional(SportsVenueServiceImpl.class, "getVenueResponseById", Long.class);

        assertReadTransactional(SportsController.class, "getCommunityTournaments", boolean.class, UserPrincipal.class);
        assertReadTransactional(SportsController.class, "getAllTournaments", String.class, String.class, int.class, int.class, UserPrincipal.class);
        assertReadTransactional(SportsController.class, "getEventById", Long.class, UserPrincipal.class);
        assertReadTransactional(SportsController.class, "getTournamentById", Long.class, UserPrincipal.class);

        assertReadTransactional(SportsTournamentSchedulerController.class, "getMatches", Long.class, UserPrincipal.class);
        assertReadTransactional(SportsTournamentSchedulerController.class, "getConfigs", UserPrincipal.class);
        assertReadTransactional(SportsTournamentSchedulerController.class, "getSchedule", Long.class, UserPrincipal.class);
    }
}
