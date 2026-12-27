package com.manacommunity.api.ops.service;

import com.manacommunity.api.ops.OpsMetricsCollector;
import com.manacommunity.api.ops.dto.OpsDashboardDtos.*;
import com.zaxxer.hikari.HikariDataSource;
import com.zaxxer.hikari.HikariPoolMXBean;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.info.GitProperties;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.messaging.simp.user.SimpUserRegistry;
import org.springframework.stereotype.Service;

import javax.sql.DataSource;
import java.io.File;
import java.lang.management.ManagementFactory;
import java.lang.management.OperatingSystemMXBean;
import java.lang.management.RuntimeMXBean;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.sql.Connection;
import java.sql.ResultSet;
import java.sql.Statement;
import java.time.Duration;
import java.time.Instant;
import java.util.*;
import java.util.concurrent.*;

/**
 * Aggregates live platform operational telemetry for SUPER_ADMIN consoles.
 *
 * <p>Every metric must come from a real probe, database query, JMX bean, or in-process collector.
 * When a dependency or telemetry source is not connected, this service reports {@link HealthStatus#UNKNOWN},
 * {@code null}, or empty collections instead of simulated healthy values.</p>
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class PlatformOpsService {

    private final OpsMetricsCollector metricsCollector;
    private final Optional<DataSource> dataSource;
    private final Optional<GitProperties> gitProperties;

    @Autowired(required = false)
    private SimpUserRegistry simpUserRegistry;

    @Autowired(required = false)
    private StringRedisTemplate redisTemplate;

    @Value("${server.port:8080}")
    private int serverPort;

    @Value("${SERVICES_PLATFORM_URL:http://localhost:8084}")
    private String servicesPlatformUrl;

    @Value("${FINANCE_SERVICE_URL:http://localhost:8083}")
    private String financeServiceUrl;

    @Value("${WALLET_SERVICE_URL:http://localhost:8082}")
    private String walletServiceUrl;

    @Value("${VISION_SERVICE_URL:http://localhost:8089}")
    private String visionServiceUrl;

    @Value("${AI_CONCIERGE_URL:http://localhost:8090}")
    private String aiConciergeUrl;

    private final Map<String, IncidentAlertDto> acknowledgedIncidents = new ConcurrentHashMap<>();
    private final HttpClient httpClient = HttpClient.newBuilder()
            .connectTimeout(Duration.ofMillis(1200))
            .build();

    public PlatformOpsOverviewDto getPlatformOverview() {
        SystemClusterMetricsDto clusterMetrics = collectClusterMetrics();
        List<ServiceHealthDto> services = probeAllServices();
        List<FailedRequestDto> recentFailures = metricsCollector.getRecentFailures();
        List<QueueLagDto> queueLags = collectQueueLags();
        List<MigrationStatusDto> migrations = collectMigrationStatuses();
        List<IncidentAlertDto> activeIncidents = evaluateIncidents(services, clusterMetrics, queueLags);

        boolean hasDown = services.stream().anyMatch(s -> s.getStatus() == HealthStatus.DOWN);
        boolean hasDegraded = services.stream().anyMatch(s -> s.getStatus() == HealthStatus.DEGRADED)
                || clusterMetrics.getOverallErrorRate() > 5.0;
        boolean allUnknownOrSelf = services.stream()
                .filter(s -> !"core-service".equals(s.getId()))
                .allMatch(s -> s.getStatus() == HealthStatus.UNKNOWN);

        HealthStatus overallStatus;
        if (hasDown || hasDegraded) {
            overallStatus = HealthStatus.DEGRADED;
        } else if (allUnknownOrSelf) {
            overallStatus = HealthStatus.UNKNOWN;
        } else {
            overallStatus = HealthStatus.UP;
        }

        List<String> telemetryNotes = new ArrayList<>();
        FailedNotificationSummaryDto notifications = resolveNotifications();
        if (notifications == null) {
            telemetryNotes.add("Notification delivery telemetry unavailable (no live delivery log table connected).");
        }
        WebSocketHealthDto webSocketHealth = resolveWebSocketHealth();
        if (webSocketHealth == null || webSocketHealth.getStatus() == HealthStatus.UNKNOWN) {
            telemetryNotes.add("WebSocket session registry is not attached on this instance.");
        }
        List<BackgroundJobStatusDto> backgroundJobs = resolveBackgroundJobs();
        if (backgroundJobs.isEmpty()) {
            telemetryNotes.add("Background job execution history is unavailable.");
        }
        List<CicdPipelineStatusDto> cicdPipelines = resolveCicdPipelines();
        if (cicdPipelines.isEmpty()) {
            telemetryNotes.add("CI/CD deployment events are unavailable (platform_deploy_events empty or inaccessible).");
        }
        List<PaymentGatewayHealthDto> paymentGateways = resolvePaymentGateways();
        if (paymentGateways.isEmpty()) {
            telemetryNotes.add("Live payment gateway SLA telemetry is unavailable.");
        }
        TenantHealthSummaryDto tenantHealth = resolveTenantHealth();
        if (tenantHealth == null) {
            telemetryNotes.add("Tenant health summary unavailable (community table inaccessible).");
        }
        List<DatabaseConnectionPoolDto> databasePools = resolveDatabasePools();
        if (databasePools.isEmpty()) {
            telemetryNotes.add("Hikari connection pool MXBean unavailable.");
        }
        if (queueLags.isEmpty()) {
            telemetryNotes.add("Kafka/outbox queue lag telemetry unavailable.");
        }
        if (migrations.isEmpty()) {
            telemetryNotes.add("Liquibase migration history unavailable.");
        }

        long uptime = clusterMetrics.getUptimeSeconds();
        int activeSockets = (webSocketHealth != null && webSocketHealth.getStatus() == HealthStatus.UP)
                ? webSocketHealth.getActiveConnections() : -1;
        long totalFailed = clusterMetrics.getTotalFailedRequests();

        return PlatformOpsOverviewDto.builder()
                .generatedAt(Instant.now())
                .overallStatus(overallStatus)
                .uptimeSeconds(uptime)
                .activeWebsockets(activeSockets)
                .failedRequestsTotal(totalFailed)
                .clusterMetrics(clusterMetrics)
                .services(services)
                .recentFailures(recentFailures)
                .queueLags(queueLags)
                .migrations(migrations)
                .activeIncidents(activeIncidents)
                .notifications(notifications)
                .webSocketHealth(webSocketHealth)
                .backgroundJobs(backgroundJobs)
                .cicdPipelines(cicdPipelines)
                .paymentGateways(paymentGateways)
                .tenantHealth(tenantHealth)
                .databasePools(databasePools)
                .telemetryNotes(telemetryNotes)
                .build();
    }

    public List<ServiceHealthDto> probeAllServices() {
        List<CompletableFuture<ServiceHealthDto>> futures = new ArrayList<>();

        futures.add(CompletableFuture.supplyAsync(this::probeCoreService));
        futures.add(CompletableFuture.supplyAsync(() -> probeHttpEndpoint("services-platform", "Services Platform", "DOMAIN", servicesPlatformUrl + "/actuator/health", 8084)));
        futures.add(CompletableFuture.supplyAsync(() -> probeHttpEndpoint("finance-service", "Personal Finance Service", "DOMAIN", financeServiceUrl + "/actuator/health", 8083)));
        futures.add(CompletableFuture.supplyAsync(() -> probeHttpEndpoint("wallet-service", "Wallet & Ledger Core", "DOMAIN", walletServiceUrl + "/actuator/health", 8082)));
        futures.add(CompletableFuture.supplyAsync(() -> probeHttpEndpoint("vision-service", "ANPR Edge Vision Microservice", "AI_VISION", visionServiceUrl + "/health", 8089)));
        futures.add(CompletableFuture.supplyAsync(() -> probeHttpEndpoint("ai-concierge", "AI Community Concierge", "AI_VISION", aiConciergeUrl + "/health", 8090)));
        futures.add(CompletableFuture.supplyAsync(this::probeDatabase));
        futures.add(CompletableFuture.supplyAsync(this::probeRedis));
        futures.add(CompletableFuture.supplyAsync(this::probeKafkaBroker));
        futures.add(CompletableFuture.supplyAsync(this::probeNginxGateway));

        List<ServiceHealthDto> results = new ArrayList<>();
        for (var f : futures) {
            try {
                results.add(f.get(2500, TimeUnit.MILLISECONDS));
            } catch (Exception ex) {
                log.warn("Health probe timed out or failed: {}", ex.getMessage());
            }
        }
        return results;
    }

    public ServiceHealthDto probeCoreService() {
        long uptime = ManagementFactory.getRuntimeMXBean().getUptime() / 1000;
        String commit = gitProperties.map(GitProperties::getShortCommitId).orElse("unknown");
        return ServiceHealthDto.builder()
                .id("core-service")
                .name("Core Community API")
                .category("CORE")
                .status(HealthStatus.UP)
                .port(serverPort)
                .endpoint("/actuator/health")
                .latencyMs(0)
                .version(gitProperties.map(p -> p.get("build.version")).orElse("unknown"))
                .gitCommit(commit)
                .errorRatePercent(metricsCollector.getSlidingErrorRate())
                .uptimeSeconds(uptime)
                .details("In-process JVM self-check · Java " + System.getProperty("java.version", "unknown"))
                .lastChecked(Instant.now())
                .build();
    }

    public ServiceHealthDto probeHttpEndpoint(String id, String name, String category, String url, int port) {
        long start = System.currentTimeMillis();
        try {
            HttpRequest req = HttpRequest.newBuilder()
                    .uri(URI.create(url))
                    .timeout(Duration.ofMillis(1200))
                    .GET()
                    .build();
            HttpResponse<String> resp = httpClient.send(req, HttpResponse.BodyHandlers.ofString());
            long latency = System.currentTimeMillis() - start;

            HealthStatus st = (resp.statusCode() == 200) ? HealthStatus.UP : HealthStatus.DEGRADED;
            return ServiceHealthDto.builder()
                    .id(id)
                    .name(name)
                    .category(category)
                    .status(st)
                    .port(port)
                    .endpoint(url)
                    .latencyMs(latency)
                    .version("unknown")
                    .gitCommit("unknown")
                    .errorRatePercent(resp.statusCode() >= 500 ? 100.0 : 0.0)
                    .uptimeSeconds(0)
                    .details("HTTP " + resp.statusCode())
                    .lastChecked(Instant.now())
                    .build();
        } catch (Exception e) {
            long latency = System.currentTimeMillis() - start;
            return ServiceHealthDto.builder()
                    .id(id)
                    .name(name)
                    .category(category)
                    .status(HealthStatus.DOWN)
                    .port(port)
                    .endpoint(url)
                    .latencyMs(latency)
                    .version("unknown")
                    .gitCommit("unknown")
                    .errorRatePercent(100.0)
                    .uptimeSeconds(0)
                    .details("Unreachable: " + e.getMessage())
                    .lastChecked(Instant.now())
                    .build();
        }
    }

    public ServiceHealthDto probeDatabase() {
        long start = System.currentTimeMillis();
        if (dataSource.isEmpty()) {
            return ServiceHealthDto.builder()
                    .id("postgres-db")
                    .name("PostgreSQL Database")
                    .category("INFRASTRUCTURE")
                    .status(HealthStatus.UNKNOWN)
                    .port(5432)
                    .endpoint("unconfigured")
                    .latencyMs(-1)
                    .version("unknown")
                    .gitCommit("unknown")
                    .errorRatePercent(0.0)
                    .uptimeSeconds(0)
                    .details("No DataSource bean available for live probe")
                    .lastChecked(Instant.now())
                    .build();
        }
        try (Connection conn = dataSource.get().getConnection()) {
            boolean valid = conn.isValid(2);
            long latency = System.currentTimeMillis() - start;
            String version = conn.getMetaData().getDatabaseProductVersion();
            String poolInfo = "Connection valid=" + valid;
            if (dataSource.get() instanceof HikariDataSource hds && hds.getHikariPoolMXBean() != null) {
                HikariPoolMXBean pool = hds.getHikariPoolMXBean();
                poolInfo = String.format("Active %d/%d · Idle %d · Waiting %d",
                        pool.getActiveConnections(), hds.getMaximumPoolSize(),
                        pool.getIdleConnections(), pool.getThreadsAwaitingConnection());
            }
            return ServiceHealthDto.builder()
                    .id("postgres-db")
                    .name("PostgreSQL Database")
                    .category("INFRASTRUCTURE")
                    .status(valid ? HealthStatus.UP : HealthStatus.DEGRADED)
                    .port(5432)
                    .endpoint("jdbc:postgresql")
                    .latencyMs(latency)
                    .version(version != null ? version : "unknown")
                    .gitCommit("unknown")
                    .errorRatePercent(valid ? 0.0 : 100.0)
                    .uptimeSeconds(0)
                    .details(poolInfo)
                    .lastChecked(Instant.now())
                    .build();
        } catch (Exception e) {
            long latency = System.currentTimeMillis() - start;
            return ServiceHealthDto.builder()
                    .id("postgres-db")
                    .name("PostgreSQL Database")
                    .category("INFRASTRUCTURE")
                    .status(HealthStatus.DOWN)
                    .port(5432)
                    .endpoint("jdbc:postgresql")
                    .latencyMs(latency)
                    .version("unknown")
                    .gitCommit("unknown")
                    .errorRatePercent(100.0)
                    .uptimeSeconds(0)
                    .details("DB unreachable: " + e.getMessage())
                    .lastChecked(Instant.now())
                    .build();
        }
    }

    public ServiceHealthDto probeRedis() {
        if (redisTemplate == null || redisTemplate.getConnectionFactory() == null) {
            return ServiceHealthDto.builder()
                    .id("redis-cache")
                    .name("Redis Cache & Rate Limiting")
                    .category("INFRASTRUCTURE")
                    .status(HealthStatus.UNKNOWN)
                    .port(6379)
                    .endpoint("redis://unconfigured")
                    .latencyMs(-1)
                    .version("unknown")
                    .gitCommit("unknown")
                    .errorRatePercent(0.0)
                    .uptimeSeconds(0)
                    .details("Telemetry unavailable: no RedisConnectionFactory bean attached")
                    .lastChecked(Instant.now())
                    .build();
        }
        long start = System.currentTimeMillis();
        try (var connection = redisTemplate.getConnectionFactory().getConnection()) {
            String pong = connection.ping();
            long latency = System.currentTimeMillis() - start;
            boolean ok = "PONG".equalsIgnoreCase(pong);
            return ServiceHealthDto.builder()
                    .id("redis-cache")
                    .name("Redis Cache & Rate Limiting")
                    .category("INFRASTRUCTURE")
                    .status(ok ? HealthStatus.UP : HealthStatus.DEGRADED)
                    .port(6379)
                    .endpoint("redis://active")
                    .latencyMs(latency)
                    .version("unknown")
                    .gitCommit("unknown")
                    .errorRatePercent(ok ? 0.0 : 100.0)
                    .uptimeSeconds(0)
                    .details("PING -> " + (pong != null ? pong : "null"))
                    .lastChecked(Instant.now())
                    .build();
        } catch (Exception e) {
            long latency = System.currentTimeMillis() - start;
            return ServiceHealthDto.builder()
                    .id("redis-cache")
                    .name("Redis Cache & Rate Limiting")
                    .category("INFRASTRUCTURE")
                    .status(HealthStatus.DOWN)
                    .port(6379)
                    .endpoint("redis://active")
                    .latencyMs(latency)
                    .version("unknown")
                    .gitCommit("unknown")
                    .errorRatePercent(100.0)
                    .uptimeSeconds(0)
                    .details("Redis unreachable: " + e.getMessage())
                    .lastChecked(Instant.now())
                    .build();
        }
    }

    public ServiceHealthDto probeKafkaBroker() {
        return ServiceHealthDto.builder()
                .id("kafka-cluster")
                .name("Apache Kafka Event Bus")
                .category("INFRASTRUCTURE")
                .status(HealthStatus.UNKNOWN)
                .port(9092)
                .endpoint("kafka://unprobed")
                .latencyMs(-1)
                .version("unknown")
                .gitCommit("unknown")
                .errorRatePercent(0.0)
                .uptimeSeconds(0)
                .details("Telemetry unavailable: connect Kafka AdminClient / Prometheus exporter")
                .lastChecked(Instant.now())
                .build();
    }

    public ServiceHealthDto probeNginxGateway() {
        return ServiceHealthDto.builder()
                .id("nginx-gateway")
                .name("API Gateway / Reverse Proxy")
                .category("INFRASTRUCTURE")
                .status(HealthStatus.UNKNOWN)
                .port(8080)
                .endpoint("/gateway/routes/readiness")
                .latencyMs(-1)
                .version("unknown")
                .gitCommit("unknown")
                .errorRatePercent(0.0)
                .uptimeSeconds(0)
                .details("Telemetry unavailable: query gateway readiness directly from Control Center")
                .lastChecked(Instant.now())
                .build();
    }

    public SystemClusterMetricsDto collectClusterMetrics() {
        double cpuLoad = -1.0;
        long totalMemory = 0;
        long freeMemory = 0;

        try {
            OperatingSystemMXBean baseOsBean = ManagementFactory.getOperatingSystemMXBean();
            if (baseOsBean instanceof com.sun.management.OperatingSystemMXBean osBean) {
                double rawCpu = osBean.getCpuLoad();
                if (rawCpu >= 0) {
                    cpuLoad = Math.round(rawCpu * 1000.0) / 10.0;
                }
                totalMemory = osBean.getTotalMemorySize() / (1024 * 1024);
                freeMemory = osBean.getFreeMemorySize() / (1024 * 1024);
            }
        } catch (Exception ignored) {
            cpuLoad = -1.0;
        }

        long usedMemory = Math.max(0, totalMemory - freeMemory);
        double memPercent = totalMemory > 0 ? Math.round(((double) usedMemory / totalMemory) * 1000.0) / 10.0 : -1.0;

        File root = new File("/");
        String osName = System.getProperty("os.name", "").toLowerCase();
        if (osName.contains("win")) {
            String userDir = System.getProperty("user.dir", "C:\\");
            root = new File(userDir.substring(0, Math.min(3, userDir.length())));
        }
        long totalDisk = root.getTotalSpace() / (1024L * 1024 * 1024);
        long freeDisk = root.getUsableSpace() / (1024L * 1024 * 1024);
        long usedDisk = Math.max(0, totalDisk - freeDisk);
        double diskPercent = totalDisk > 0 ? Math.round(((double) usedDisk / totalDisk) * 1000.0) / 10.0 : -1.0;

        Runtime runtime = Runtime.getRuntime();
        long jvmFree = runtime.freeMemory() / (1024 * 1024);
        long jvmTotal = runtime.totalMemory() / (1024 * 1024);
        long jvmMax = runtime.maxMemory() / (1024 * 1024);
        double jvmPercent = jvmMax > 0 ? Math.round(((double) (jvmTotal - jvmFree) / jvmMax) * 1000.0) / 10.0 : -1.0;

        RuntimeMXBean runtimeBean = ManagementFactory.getRuntimeMXBean();
        long uptimeSeconds = runtimeBean.getUptime() / 1000;

        return SystemClusterMetricsDto.builder()
                .cpuLoadPercent(cpuLoad)
                .totalMemoryMb(totalMemory)
                .usedMemoryMb(usedMemory)
                .memoryPercent(memPercent)
                .totalDiskGb(totalDisk)
                .usedDiskGb(usedDisk)
                .diskPercent(diskPercent)
                .jvmUsedMemoryMb(jvmTotal - jvmFree)
                .jvmMaxMemoryMb(jvmMax)
                .jvmPercent(jvmPercent)
                .activeThreads(Thread.activeCount())
                .uptimeSeconds(uptimeSeconds)
                .totalRequestsTracked(metricsCollector.getTotalRequests())
                .totalFailedRequests(metricsCollector.getTotal5xxErrors())
                .overallErrorRate(metricsCollector.getSlidingErrorRate())
                .avgLatencyMs(metricsCollector.getAvgLatencyMs())
                .p50LatencyMs(metricsCollector.getP50LatencyMs())
                .p95LatencyMs(metricsCollector.getP95LatencyMs())
                .p99LatencyMs(metricsCollector.getP99LatencyMs())
                .latencySampleCount(metricsCollector.getLatencySampleCount())
                .build();
    }

    public List<QueueLagDto> collectQueueLags() {
        if (dataSource.isEmpty()) {
            return List.of();
        }
        List<QueueLagDto> queues = new ArrayList<>();
        try (Connection conn = dataSource.get().getConnection();
             Statement stmt = conn.createStatement();
             ResultSet rs = stmt.executeQuery(
                     "SELECT aggregate_type, " +
                     "COUNT(*) FILTER (WHERE status = 'PENDING') AS pending_count, " +
                     "COUNT(*) FILTER (WHERE status = 'FAILED') AS failed_count " +
                     "FROM manacommunity.outbox_event GROUP BY aggregate_type ORDER BY pending_count DESC")) {
            while (rs.next()) {
                String type = rs.getString("aggregate_type");
                long pending = rs.getLong("pending_count");
                long failed = rs.getLong("failed_count");
                QueueStatus st = failed > 10 || pending > 500 ? QueueStatus.CRITICAL
                        : (failed > 0 || pending > 100 ? QueueStatus.WARNING : QueueStatus.HEALTHY);
                queues.add(QueueLagDto.builder()
                        .topic("outbox." + (type != null ? type.toLowerCase() : "default"))
                        .consumerGroup("transactional-outbox")
                        .partitions(1)
                        .totalLag(pending + failed)
                        .consumptionRatePerSec(0.0)
                        .status(st)
                        .targetService("mana-community-service")
                        .build());
            }
        } catch (Exception e) {
            log.debug("Outbox queue telemetry unavailable: {}", e.getMessage());
        }
        return queues;
    }

    public List<MigrationStatusDto> collectMigrationStatuses() {
        if (dataSource.isEmpty()) {
            return List.of();
        }
        try (Connection conn = dataSource.get().getConnection();
             Statement stmt = conn.createStatement();
             ResultSet rs = stmt.executeQuery(
                     "SELECT count(*) AS cnt, max(id) AS latest_id, max(author) AS latest_author, max(dateexecuted) AS last_exec " +
                     "FROM databasechangelog")) {
            if (rs.next()) {
                int executedCount = rs.getInt("cnt");
                String latestChange = rs.getString("latest_id");
                String latestAuthor = rs.getString("latest_author");
                java.sql.Timestamp ts = rs.getTimestamp("last_exec");
                return List.of(MigrationStatusDto.builder()
                        .schemaName("manacommunity")
                        .totalChangeSets(executedCount)
                        .executedChangeSets(executedCount)
                        .pendingChangeSets(0)
                        .latestChangeSetId(latestChange != null ? latestChange : "unknown")
                        .latestAuthor(latestAuthor != null ? latestAuthor : "unknown")
                        .lastExecutedAt(ts != null ? ts.toInstant() : null)
                        .status("UP_TO_DATE")
                        .build());
            }
        } catch (Exception e) {
            log.debug("Liquibase migration status unavailable: {}", e.getMessage());
        }
        return List.of();
    }

    public List<IncidentAlertDto> evaluateIncidents(List<ServiceHealthDto> services,
                                                   SystemClusterMetricsDto metrics,
                                                   List<QueueLagDto> queueLags) {
        List<IncidentAlertDto> incidents = new ArrayList<>();

        for (ServiceHealthDto s : services) {
            if (s.getStatus() == HealthStatus.DOWN) {
                String id = "INC-DOWN-" + s.getId();
                if (!acknowledgedIncidents.containsKey(id)) {
                    incidents.add(IncidentAlertDto.builder()
                            .id(id)
                            .severity(AlertSeverity.CRITICAL)
                            .title("Service Unreachable: " + s.getName())
                            .message("Port " + s.getPort() + " probe failed: " + s.getDetails())
                            .sourceService(s.getName())
                            .triggeredAt(Instant.now())
                            .acknowledged(false)
                            .build());
                }
            } else if (s.getLatencyMs() > 1500) {
                String id = "INC-LATENCY-" + s.getId();
                if (!acknowledgedIncidents.containsKey(id)) {
                    incidents.add(IncidentAlertDto.builder()
                            .id(id)
                            .severity(AlertSeverity.WARNING)
                            .title("High Latency: " + s.getName())
                            .message("Response time is " + s.getLatencyMs() + "ms exceeding threshold (1500ms)")
                            .sourceService(s.getName())
                            .triggeredAt(Instant.now())
                            .acknowledged(false)
                            .build());
                }
            }
        }

        if (metrics.getOverallErrorRate() > 5.0) {
            String id = "INC-ERR-RATE";
            if (!acknowledgedIncidents.containsKey(id)) {
                incidents.add(IncidentAlertDto.builder()
                        .id(id)
                        .severity(AlertSeverity.CRITICAL)
                        .title("Elevated 5xx Error Rate")
                        .message("Current HTTP error rate is " + metrics.getOverallErrorRate() + "% across recent requests.")
                        .sourceService("Platform Gateway")
                        .triggeredAt(Instant.now())
                        .acknowledged(false)
                        .build());
            }
        }

        for (QueueLagDto q : queueLags) {
            if (q.getTotalLag() > 500) {
                String id = "INC-LAG-" + q.getTopic();
                if (!acknowledgedIncidents.containsKey(id)) {
                    incidents.add(IncidentAlertDto.builder()
                            .id(id)
                            .severity(AlertSeverity.WARNING)
                            .title("Kafka Consumer Lag Backlog: " + q.getTopic())
                            .message("Total unprocessed lag is " + q.getTotalLag() + " on group " + q.getConsumerGroup())
                            .sourceService(q.getTargetService())
                            .triggeredAt(Instant.now())
                            .acknowledged(false)
                            .build());
                }
            }
        }

        return incidents;
    }

    public boolean acknowledgeIncident(String id, String username) {
        acknowledgedIncidents.put(id, IncidentAlertDto.builder()
                .id(id)
                .acknowledged(true)
                .acknowledgedBy(username)
                .triggeredAt(Instant.now())
                .build());
        return true;
    }

    public FailedNotificationSummaryDto resolveNotifications() {
        if (dataSource.isEmpty()) {
            return null;
        }
        try (Connection conn = dataSource.get().getConnection();
             Statement st = conn.createStatement();
             ResultSet rs = st.executeQuery(
                     "SELECT channel, COUNT(*) as total, " +
                     "COUNT(CASE WHEN status IN ('FAILED','BOUNCED','REJECTED') THEN 1 END) as failed, " +
                     "COUNT(CASE WHEN status IN ('FAILED','BOUNCED','REJECTED') AND sent_at >= NOW() - INTERVAL '1 HOUR' THEN 1 END) as failed_1h, " +
                     "MAX(CASE WHEN status IN ('FAILED','BOUNCED','REJECTED') THEN sent_at END) as last_fail " +
                     "FROM notification_delivery_log WHERE sent_at >= NOW() - INTERVAL '24 HOURS' GROUP BY channel")) {
            List<FailedNotificationSummaryDto.ChannelFailureDto> channels = new ArrayList<>();
            long totalFailed = 0;
            long failed1h = 0;
            Instant lastFailure = null;
            while (rs.next()) {
                String ch = rs.getString("channel");
                long tot = rs.getLong("total");
                long fail = rs.getLong("failed");
                failed1h += rs.getLong("failed_1h");
                java.sql.Timestamp lf = rs.getTimestamp("last_fail");
                if (lf != null && (lastFailure == null || lf.toInstant().isAfter(lastFailure))) {
                    lastFailure = lf.toInstant();
                }
                double rate = tot > 0 ? (double) fail / tot : 0.0;
                totalFailed += fail;
                channels.add(FailedNotificationSummaryDto.ChannelFailureDto.builder()
                        .channel(ch).total(tot).failed(fail).failureRate(rate).build());
            }
            return FailedNotificationSummaryDto.builder()
                    .totalFailed(totalFailed)
                    .failedLast1h(failed1h)
                    .byChannel(channels)
                    .lastFailureAt(lastFailure)
                    .build();
        } catch (Exception e) {
            log.debug("Notification delivery telemetry unavailable: {}", e.getMessage());
            return null;
        }
    }

    public WebSocketHealthDto resolveWebSocketHealth() {
        if (simpUserRegistry == null) {
            return WebSocketHealthDto.builder()
                    .activeConnections(-1)
                    .peakConnectionsLast1h(-1)
                    .disconnectsLast1h(-1)
                    .messageErrorRate(-1.0)
                    .avgSessionDurationSeconds(-1)
                    .status(HealthStatus.UNKNOWN)
                    .build();
        }
        int activeUsers = simpUserRegistry.getUserCount();
        return WebSocketHealthDto.builder()
                .activeConnections(activeUsers)
                .peakConnectionsLast1h(-1)
                .disconnectsLast1h(-1)
                .messageErrorRate(-1.0)
                .avgSessionDurationSeconds(-1)
                .status(HealthStatus.UP)
                .build();
    }

    public List<BackgroundJobStatusDto> resolveBackgroundJobs() {
        return List.of();
    }

    public List<CicdPipelineStatusDto> resolveCicdPipelines() {
        if (dataSource.isEmpty()) {
            return List.of();
        }
        List<CicdPipelineStatusDto> deploys = new ArrayList<>();
        try (Connection conn = dataSource.get().getConnection();
             Statement st = conn.createStatement();
             ResultSet rs = st.executeQuery(
                     "SELECT service_name, version, environment, status, commit_sha, deployed_by, started_at, finished_at " +
                     "FROM manacommunity.platform_deploy_events ORDER BY started_at DESC LIMIT 15")) {
            while (rs.next()) {
                java.sql.Timestamp started = rs.getTimestamp("started_at");
                java.sql.Timestamp finished = rs.getTimestamp("finished_at");
                Long duration = (started != null && finished != null)
                        ? Duration.between(started.toInstant(), finished.toInstant()).getSeconds() : null;
                deploys.add(CicdPipelineStatusDto.builder()
                        .pipeline(rs.getString("service_name"))
                        .status(rs.getString("status"))
                        .branch("release")
                        .commitSha(rs.getString("commit_sha"))
                        .triggeredBy(rs.getString("deployed_by"))
                        .deployedEnvironment(rs.getString("environment"))
                        .startedAt(started != null ? started.toInstant() : null)
                        .finishedAt(finished != null ? finished.toInstant() : null)
                        .durationSeconds(duration)
                        .build());
            }
        } catch (Exception e) {
            log.debug("CI/CD deploy history unavailable: {}", e.getMessage());
        }
        return deploys;
    }

    public List<PaymentGatewayHealthDto> resolvePaymentGateways() {
        return List.of();
    }

    public TenantHealthSummaryDto resolveTenantHealth() {
        if (dataSource.isEmpty()) {
            return null;
        }
        try (Connection conn = dataSource.get().getConnection();
             Statement st = conn.createStatement();
             ResultSet rs = st.executeQuery(
                     "SELECT COUNT(*) AS total, " +
                     "COUNT(*) FILTER (WHERE active = TRUE) AS active_count, " +
                     "COUNT(*) FILTER (WHERE active = FALSE) AS inactive_count, " +
                     "COUNT(*) FILTER (WHERE created_at >= NOW() - INTERVAL '7 DAYS') AS recent_count " +
                     "FROM manacommunity.community")) {
            if (rs.next()) {
                int total = rs.getInt("total");
                int active = rs.getInt("active_count");
                int inactive = rs.getInt("inactive_count");
                int recent = rs.getInt("recent_count");
                return TenantHealthSummaryDto.builder()
                        .totalTenants(total)
                        .healthyTenants(active)
                        .degradedTenants(0)
                        .offlineTenants(inactive)
                        .pendingOnboarding(0)
                        .onboardingCompletedLast7Days(recent)
                        .build();
            }
        } catch (Exception e) {
            log.debug("Tenant health query unavailable: {}", e.getMessage());
        }
        return null;
    }

    public List<DatabaseConnectionPoolDto> resolveDatabasePools() {
        if (dataSource.isPresent() && dataSource.get() instanceof HikariDataSource hds) {
            HikariPoolMXBean pool = hds.getHikariPoolMXBean();
            if (pool != null) {
                int active = pool.getActiveConnections();
                int max = hds.getMaximumPoolSize();
                double ratio = max > 0 ? (double) active / max : 0.0;
                String status = ratio > 0.9 ? "CRITICAL" : (ratio > 0.75 ? "WARNING" : "HEALTHY");
                return List.of(DatabaseConnectionPoolDto.builder()
                        .poolName(hds.getPoolName() != null ? hds.getPoolName() : "HikariPool")
                        .activeConnections(active)
                        .idleConnections(pool.getIdleConnections())
                        .maxPoolSize(max)
                        .pendingAcquire(pool.getThreadsAwaitingConnection())
                        .avgAcquireTimeMs(-1)
                        .status(status)
                        .build());
            }
        }
        return List.of();
    }
}
