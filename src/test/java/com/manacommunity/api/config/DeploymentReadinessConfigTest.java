package com.manacommunity.api.config;

import org.junit.jupiter.api.Test;
import org.yaml.snakeyaml.Yaml;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;

class DeploymentReadinessConfigTest {

    @SuppressWarnings("unchecked")
    private Map<String, Object> loadYaml(String relativePath) throws IOException {
        String content = Files.readString(Path.of(relativePath));
        return new Yaml().load(content);
    }

    @Test
    @SuppressWarnings("unchecked")
    void testProdProfileRemovesInsecureFallbacksAndDevCors() throws IOException {
        String raw = Files.readString(Path.of("src/main/resources/application-prod.yaml"));
        assertFalse(raw.contains("YOUR_AWS_ACCESS_KEY"), "Prod config must not keep placeholder AWS access key");
        assertFalse(raw.contains("YOUR_AWS_SECRET_KEY"), "Prod config must not keep placeholder AWS secret key");

        Map<String, Object> yaml = loadYaml("src/main/resources/application-prod.yaml");
        Map<String, Object> spring = (Map<String, Object>) yaml.get("spring");
        Map<String, Object> flyway = (Map<String, Object>) spring.get("flyway");
        // Seed data is recorded at V999, so spring.flyway.out-of-order must stay true in production.
        assertEquals(Boolean.TRUE, flyway.get("out-of-order"));

        Map<String, Object> app = (Map<String, Object>) yaml.get("app");
        Map<String, Object> cors = (Map<String, Object>) app.get("cors");
        String origins = String.valueOf(cors.get("allowed-origins"));
        assertFalse(origins.contains("localhost"), "Prod default CORS must not allow localhost");
        assertFalse(origins.contains("dev.manacommunityhub.com"), "Prod default CORS must not allow dev origin");
    }

    @Test
    void testSystemdRequiresEnvFileAndDeployScriptEnforcesStrictHealthCheck() throws IOException {
        String service = Files.readString(Path.of("deploy/backend.service"));
        assertTrue(service.contains("ConditionPathExists=/etc/mana-community/env"));
        assertTrue(service.contains("EnvironmentFile=/etc/mana-community/env"));
        assertFalse(service.contains("EnvironmentFile=-/etc/mana-community/env"),
                "Systemd EnvironmentFile must be required, not optional");

        String deployScript = Files.readString(Path.of("deploy/deploy-backend.sh"));
        assertTrue(deployScript.contains("validate_prod_env"));
        assertTrue(deployScript.contains("verify_health_loop"));
        assertTrue(deployScript.contains("ROLLBACK"));
        assertFalse(deployScript.contains("\"$HTTP_STATUS\" = \"401\""),
                "Health check must not treat 401/403 as healthy");
        assertFalse(deployScript.contains("\"$HTTP_STATUS\" = \"403\""),
                "Health check must not treat 401/403 as healthy");

        assertTrue(Files.exists(Path.of("deploy/backup-postgres.sh")));
        assertTrue(Files.exists(Path.of("deploy/verify-restore.sh")));
        assertTrue(Files.exists(Path.of("deploy/mana-db-backup.service")));
        assertTrue(Files.exists(Path.of("deploy/mana-db-backup.timer")));
    }

    @Test
    @SuppressWarnings("unchecked")
    void testMonitoringStackPinsImagesFixesLogMountAndWiresAlertmanager() throws IOException {
        Map<String, Object> compose = loadYaml("monitoring/docker-compose.yml");
        Map<String, Object> services = (Map<String, Object>) compose.get("services");

        assertTrue(services.containsKey("alertmanager"), "Alertmanager service must be defined");
        for (Map.Entry<String, Object> entry : services.entrySet()) {
            Map<String, Object> svc = (Map<String, Object>) entry.getValue();
            String image = String.valueOf(svc.get("image"));
            assertFalse(image.endsWith(":latest"), "Monitoring image must be pinned: " + entry.getKey() + " -> " + image);
        }

        Map<String, Object> promtail = (Map<String, Object>) services.get("promtail");
        List<String> volumes = (List<String>) promtail.get("volumes");
        assertTrue(volumes.stream().anyMatch(v -> v.contains("/var/log/mana-community") && v.contains(":/var/log/mana:ro")),
                "Promtail must mount prod LOG_DIR (/var/log/mana-community)");

        Map<String, Object> prom = loadYaml("monitoring/prometheus/prometheus.yml");
        assertNotNull(prom.get("alerting"), "Prometheus alerting section must be active (not commented out)");
        assertTrue(Files.exists(Path.of("monitoring/alertmanager/alertmanager.yml")));
    }

    @Test
    @SuppressWarnings("unchecked")
    void testReleaseWorkflowsDoNotDuplicateMainPushTrigger() throws IOException {
        Map<String, Object> mainWf = loadYaml(".github/workflows/main.yml");
        Map<String, Object> mainOn = (Map<String, Object>) (
                mainWf.containsKey("on") ? mainWf.get("on") : mainWf.get(Boolean.TRUE));
        assertNotNull(mainOn, "Workflow 'on' trigger must be present");
        assertFalse(mainOn.containsKey("push"), "Legacy main.yml must not duplicate push-to-main deploy trigger");

        Map<String, Object> prodWf = loadYaml(".github/workflows/prod.yml");
        Map<String, Object> jobs = (Map<String, Object>) prodWf.get("jobs");
        assertTrue(jobs.containsKey("quality-gate"));
        Map<String, Object> deploy = (Map<String, Object>) jobs.get("deploy");
        assertEquals("quality-gate", deploy.get("needs"));
    }
}
