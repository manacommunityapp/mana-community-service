package com.manacommunity.api.testing.contract;

import com.manacommunity.api.adtech.controller.AdTechController;
import com.manacommunity.api.amenity.controller.AmenityBookingController;
import com.manacommunity.api.analytics.controller.PilotConfigController;
import com.manacommunity.api.communityops.dashboard.CommunityOpsDashboardController;
import com.manacommunity.api.controller.FeedController;
import com.manacommunity.api.controller.JewelleryController;
import com.manacommunity.api.events.controller.EventNotificationController;
import com.manacommunity.api.finance.controller.RechargeController;
import com.manacommunity.api.food.controller.FoodCommunityKitchenController;
import com.manacommunity.api.food.controller.FoodCorporateController;
import com.manacommunity.api.food.controller.FoodDiningController;
import com.manacommunity.api.food.controller.FoodGroceryController;
import com.manacommunity.api.food.controller.FoodPantryController;
import com.manacommunity.api.food.controller.FoodSubscriptionController;
import com.manacommunity.api.fulfillment.controller.FulfillmentController;
import com.manacommunity.api.guard.controller.ShiftHandoverController;
import com.manacommunity.api.healthcare.controller.CaregiverConsentController;
import com.manacommunity.api.healthcare.controller.DiagnosticsSlaController;
import com.manacommunity.api.healthcare.controller.DoctorUtilizationController;
import com.manacommunity.api.healthcare.controller.NoShowController;
import com.manacommunity.api.healthcare.controller.ProviderCredentialController;
import com.manacommunity.api.healthcare.controller.ReferralController;
import com.manacommunity.api.hrm.controller.HrEmployeeController;
import com.manacommunity.api.hrm.controller.HrLeaveController;
import com.manacommunity.api.hrm.controller.HrOffboardingController;
import com.manacommunity.api.hrm.controller.HrOnboardingController;
import com.manacommunity.api.hrm.controller.HrOrganizationController;
import com.manacommunity.api.identity.portability.controller.PortabilityController;
import com.manacommunity.api.iot.metering.SmartMeterController;
import com.manacommunity.api.kyc.controller.KycController;
import com.manacommunity.api.mobile.schoolbus.SchoolBusController;
import com.manacommunity.api.mobility.controller.MobilityController;
import com.manacommunity.api.mw.controller.MwHandoverController;
import com.manacommunity.api.mw.controller.MwJobsController;
import com.manacommunity.api.mw.controller.MwOperationalController;
import com.manacommunity.api.mw.controller.MwWorkforcePoolController;
import com.manacommunity.api.notification.orchestrator.NotificationPreferenceController;
import com.manacommunity.api.opsresilience.controller.OpsResilienceController;
import com.manacommunity.api.parking.controller.ParkingController;
import com.manacommunity.api.pet.controller.PetController;
import com.manacommunity.api.release.controller.ReleaseSafetyAndChaosController;
import com.manacommunity.api.resident.household.HouseholdController;
import com.manacommunity.api.safety.controller.SecurityIncidentController;
import com.manacommunity.api.sports.controller.SportsVendorController;
import com.manacommunity.api.sports.scheduler.SportsLiveScoringController;
import com.manacommunity.api.trip.controller.TripController;
import com.manacommunity.api.user.controller.AuthController;
import com.manacommunity.api.vendor.controller.VmsProcurementController;
import com.manacommunity.platform.ops.PlatformOpsController;
import com.manacommunity.resident.dashboard.ResidentDashboardController;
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
                MwWorkforcePoolController.class,
                PortabilityController.class,
                ShiftHandoverController.class,
                KycController.class,
                PlatformOpsController.class,
                ResidentDashboardController.class,
                FoodDiningController.class,
                FoodGroceryController.class,
                FoodPantryController.class,
                FoodSubscriptionController.class,
                FoodCommunityKitchenController.class,
                FoodCorporateController.class,
                JewelleryController.class,
                FulfillmentController.class,
                NotificationPreferenceController.class,
                SchoolBusController.class,
                SecurityIncidentController.class,
                HrLeaveController.class,
                HrEmployeeController.class,
                HrOnboardingController.class,
                HrOffboardingController.class,
                HrOrganizationController.class,
                EventNotificationController.class,
                ParkingController.class,
                TripController.class,
                SmartMeterController.class,
                RechargeController.class,
                CaregiverConsentController.class,
                ReferralController.class,
                NoShowController.class,
                HouseholdController.class,
                DoctorUtilizationController.class,
                ProviderCredentialController.class,
                DiagnosticsSlaController.class,
                MobilityController.class,
                AdTechController.class,
                PetController.class,
                CommunityOpsDashboardController.class,
                VmsProcurementController.class,
                FeedController.class,
                SportsVendorController.class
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
                "PUT /api/v1/mw/pool/{}/listings/{}/applications/{}",
                "GET /api/identity/portability/my-token",
                "POST /api/identity/portability/generate",
                "GET /api/identity/reputation/my",
                "GET /api/identity/portability/federated",
                "GET /api/guard/handovers/history",
                "POST /api/guard/handovers/{}/acknowledge",
                "GET /api/kyc/my-status",
                "POST /api/kyc/{}/verify-otp",
                "POST /api/kyc/{}/approve",
                "POST /api/kyc/{}/reject",
                "GET /api/platform/ops/metrics/history",
                "GET /api/platform/ops/security/incidents",
                "PUT /api/platform/ops/alerts/{}/resolve",
                "POST /api/resident/dashboard/refresh",
                "PUT /api/v1/food/dining/reservations/{}/check-in",
                "PUT /api/v1/food/dining/reservations/{}/cancel",
                "GET /api/v1/food/dining/waitlist/restaurant/{}",
                "POST /api/v1/food/grocery/stores/{}/products",
                "POST /api/v1/food/grocery/wishlist/{}",
                "PATCH /api/v1/food/pantry/items/{}/consume",
                "PATCH /api/v1/food/subscriptions/{}/pause",
                "PATCH /api/v1/food/subscriptions/{}/cancel",
                "POST /api/food/community-kitchens/bookings",
                "GET /api/food/community-kitchens/bookings/mine",
                "GET /api/food/corporate/accounts/{}/cafeterias",
                "POST /api/food/corporate/accounts/{}/catering-requests",
                "POST /api/jewellery/wishlist/{}",
                "GET /api/fulfillment/{}/delivery",
                "GET /api/notifications/preferences/user/{}",
                "PUT /api/notifications/preferences/user/{}/bulk",
                "GET /api/mobility/school-bus/my-children",
                "PATCH /api/guard/incidents/{}/status",
                "PUT /api/guard/incidents/{}/status",
                "PATCH /api/security/incidents/{}/status",
                "PUT /api/security/incidents/{}/status",
                "GET /api/v1/hr/leaves/organizations/{}/leave-types",
                "POST /api/v1/hr/leaves/organizations/{}/leave-types",
                "GET /api/v1/hr/leaves/organizations/{}/employees/{}/balances",
                "GET /api/v1/hr/leaves/organizations/{}/employees/{}/balance",
                "GET /api/v1/hr/organizations/{}/employees/me",
                "PATCH /api/v1/hr/organizations/{}/employees/me",
                "GET /api/v1/hr/organizations/{}/onboarding/employees/{}/tasks",
                "POST /api/v1/hr/organizations/{}/onboarding/tasks/{}/complete",
                "GET /api/v1/hr/organizations/{}/onboarding/pending",
                "GET /api/v1/hr/organizations/{}/offboarding/employees/{}/tasks",
                "POST /api/v1/hr/organizations/{}/offboarding/tasks/{}/complete",
                "GET /api/v1/hr/organizations/{}/holidays",
                "POST /api/v1/hr/organizations/{}/holidays",
                "PUT /api/events/{}/notifications/pause-all",
                "PUT /api/events/{}/notifications/resume-all",
                "DELETE /api/events/{}/notifications/cancel-all",
                "POST /api/parking/marketplace/bookings",
                "GET /api/parking/marketplace/bookings/my",
                "POST /api/trips/{}/join",
                "POST /api/trips/{}/checkin/scan",
                "GET /api/v1/iot/metering/community/{}/consumption",
                "PUT /api/v1/mw/pool/my-applications/{}/consent",
                "GET /api/recharge/operators",
                "GET /api/healthcare/caregiver-consent",
                "DELETE /api/healthcare/caregiver-consent/{}",
                "PUT /api/healthcare/referrals/{}/accept",
                "PUT /api/healthcare/referrals/{}/complete",
                "PUT /api/healthcare/no-shows/{}/excuse",
                "PUT /api/healthcare/no-shows/{}/confirm",
                "GET /api/households/my/vehicles",
                "POST /api/households/my/vehicles",
                "PUT /api/households/my/vehicles/{}",
                "DELETE /api/households/my/vehicles/{}",
                "GET /api/healthcare/utilization/summary",
                "GET /api/healthcare/credentials/expiring",
                "PUT /api/healthcare/credentials/{}",
                "GET /api/healthcare/diagnostics/breached",
                "GET /api/healthcare/diagnostics/patient/{}",
                "POST /api/healthcare/diagnostics",
                "PUT /api/healthcare/diagnostics/{}/status",
                "GET /api/mobility/carpool/offers",
                "POST /api/mobility/carpool/offers",
                "POST /api/mobility/carpool/offers/{}/join",
                "POST /api/mobility/journeys/offers/{}/leave",
                "GET /api/adtech/placements",
                "POST /api/adtech/campaigns",
                "POST /api/adtech/campaigns/{}/submit",
                "POST /api/adtech/campaigns/{}/approve",
                "POST /api/adtech/campaigns/{}/return-for-changes",
                "GET /api/adtech/campaigns/{}/report",
                "GET /api/adtech/campaigns/{}/audit",
                "GET /api/adtech/advertisers",
                "POST /api/adtech/advertisers",
                "PATCH /api/adtech/advertisers/{}/status",
                "GET /api/adtech/inventory/participations",
                "POST /api/adtech/inventory/community/request",
                "PATCH /api/adtech/inventory/communities/{}/{}",
                "GET /api/adtech/campaigns/{}/leads",
                "POST /api/adtech/campaigns/{}/lead",
                "PATCH /api/adtech/leads/{}",
                "GET /api/adtech/campaigns/{}/activations",
                "POST /api/adtech/campaigns/{}/activations",
                "PATCH /api/adtech/activations/{}",
                "GET /api/pets/services",
                "POST /api/pets/services/{}/book",
                "GET /api/pets/bookings/mine",
                "GET /api/mobility/school-bus/routes",
                "GET /api/mobility/school-bus/routes/{}",
                "GET /api/mobility/school-bus/routes/{}/passengers",
                "PUT /api/mobility/school-bus/routes/{}/geofence",
                "GET /api/community/{}/ops/snapshot",
                "GET /api/vendor/procurement/requests",
                "POST /api/vendor/procurement/requests",
                "POST /api/vendor/procurement/requests/{}/approve",
                "GET /api/vendor/procurement/quotations",
                "POST /api/vendor/procurement/quotations",
                "GET /api/vendor/procurement/orders",
                "POST /api/vendor/procurement/orders",
                "POST /api/vendor/procurement/orders/{}/status",
                "GET /api/vendor/procurement/grn",
                "POST /api/vendor/procurement/grn",
                "POST /api/kyc/document/upload",
                "GET /api/posts/mine",
                "GET /api/sports/vendor/coaching/coaches",
                "GET /api/sports/vendor/coaching/batches",
                "GET /api/sports/vendor/officials",
                "POST /api/vendor/procurement/invoices/{}/match-3way"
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
                        .replaceAll("/+", "/")
                        .replaceAll("/+$", "");
                out.add(httpMethod + " " + full);
            }
        }
    }
}
