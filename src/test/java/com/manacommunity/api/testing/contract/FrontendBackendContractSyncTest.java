package com.manacommunity.api.testing.contract;

import com.manacommunity.api.amenity.controller.AmenityBookingController;
import com.manacommunity.api.analytics.controller.PilotConfigController;
import com.manacommunity.api.mw.controller.MwHandoverController;
import com.manacommunity.api.mw.controller.MwJobsController;
import com.manacommunity.api.mw.controller.MwOperationalController;
import com.manacommunity.api.mw.controller.MwWorkforcePoolController;
import com.manacommunity.api.opsresilience.controller.OpsResilienceController;
import com.manacommunity.api.release.controller.ReleaseSafetyAndChaosController;
import com.manacommunity.api.sports.scheduler.SportsLiveScoringController;
import com.manacommunity.api.user.controller.AuthController;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.web.bind.annotation.*;

import java.lang.reflect.Method;
import java.util.*;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Verifies that critical Spring Boot controller endpoints consumed by the React
 * frontend remain present with matching HTTP methods and URI paths.
 */
@DisplayName("Frontend <-> Backend Controller Route Contract Verification")
class FrontendBackendContractSyncTest {

    @Test
    @DisplayName("Critical frontend-consumed endpoints exist on backend controllers")
    void criticalFrontendEndpointsMatchBackendControllers() {
        Set<String> declaredRoutes = new HashSet<>();
        for (Class<?> ctrl : List.of(
                AuthController.class,
                PilotConfigController.class,
                ReleaseSafetyAndChaosController.class,
                OpsResilienceController.class,
                AmenityBookingController.class,
                SportsLiveScoringController.class,
                MwJobsController.class,
                MwHandoverController.class,
                MwOperationalController.class,
                MwWorkforcePoolController.class
        )) {
            declaredRoutes.addAll(extractControllerRoutes(ctrl));
        }

        List<String> requiredContracts = List.of(
                "POST /api/auth/login",
                "GET /api/auth/public-key",
                "GET /api/v1/communities/{}/pilot-config",
                "GET /api/v1/release/flags/evaluate",
                "POST /api/v1/release/flags/{}/telemetry",
                "POST /api/v1/release/chaos/start",
                "POST /api/v1/release/chaos/{}/verify-gate",
                "POST /api/v1/release/chaos/{}/abort",
                "POST /api/v1/ops/guard-express/checkin",
                "GET /api/v1/ops/guard-express/overrides",
                "POST /api/v1/ops/accounting-rules/evaluate",
                "POST /api/v1/ops/postmortems/guardrails/{}/verify",
                "POST /api/v1/ops/postmortems/{}/close",
                "POST /api/amenity-booking/book/{}",
                "POST /api/amenity-booking/cancel/{}",
                "GET /api/tournament/match/{}/live",
                "GET /api/tournament/match/{}/events",
                "POST /api/tournament/match/{}/ball",
                "GET /api/v1/mw/jobs/{}/listings",
                "PUT /api/v1/mw/jobs/{}/listings/{}/pause",
                "PUT /api/v1/mw/jobs/{}/listings/{}/close",
                "PUT /api/v1/mw/jobs/{}/listings/{}/applications/{}",
                "POST /api/v1/mw/handover/{}/handovers",
                "PUT /api/v1/mw/handover/{}/handovers/{}/acknowledge",
                "POST /api/v1/mw/operational/{}/assignments",
                "PUT /api/v1/mw/operational/{}/assignments/{}/start",
                "PUT /api/v1/mw/operational/{}/assignments/{}/complete",
                "PUT /api/v1/mw/pool/{}/applications/{}",
                "PUT /api/v1/mw/pool/{}/listings/{}/applications/{}"
        );

        for (String expected : requiredContracts) {
            assertThat(declaredRoutes)
                    .as("Expected controller route %s to remain published", expected)
                    .contains(expected);
        }
    }

    private static Set<String> extractControllerRoutes(Class<?> controllerClass) {
        RequestMapping classMapping = controllerClass.getAnnotation(RequestMapping.class);
        String[] basePaths = (classMapping != null && classMapping.value().length > 0)
                ? classMapping.value()
                : new String[]{""};

        Set<String> routes = new HashSet<>();
        for (Method m : controllerClass.getDeclaredMethods()) {
            addRoutes(routes, basePaths, "GET", m.getAnnotation(GetMapping.class) != null ? m.getAnnotation(GetMapping.class).value() : null);
            addRoutes(routes, basePaths, "POST", m.getAnnotation(PostMapping.class) != null ? m.getAnnotation(PostMapping.class).value() : null);
            addRoutes(routes, basePaths, "PUT", m.getAnnotation(PutMapping.class) != null ? m.getAnnotation(PutMapping.class).value() : null);
            addRoutes(routes, basePaths, "PATCH", m.getAnnotation(PatchMapping.class) != null ? m.getAnnotation(PatchMapping.class).value() : null);
            addRoutes(routes, basePaths, "DELETE", m.getAnnotation(DeleteMapping.class) != null ? m.getAnnotation(DeleteMapping.class).value() : null);
            RequestMapping rm = m.getAnnotation(RequestMapping.class);
            if (rm != null) {
                RequestMethod[] methods = rm.method().length > 0 ? rm.method() : RequestMethod.values();
                for (RequestMethod method : methods) {
                    addRoutes(routes, basePaths, method.name(), rm.value());
                }
            }
        }
        return routes;
    }

    private static void addRoutes(Set<String> out, String[] basePaths, String httpMethod, String[] subPaths) {
        if (subPaths == null) return;
        String[] effectiveSubs = subPaths.length == 0 ? new String[]{""} : subPaths;
        for (String base : basePaths) {
            for (String sub : effectiveSubs) {
                String full = (base + "/" + sub)
                        .replaceAll("\\{[^}]+\\}", "{}")
                        .replaceAll("/+", "/");
                out.add(httpMethod + " " + full);
            }
        }
    }
}
