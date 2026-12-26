package com.tradex.flashtrade.service;

import com.tradex.flashtrade.exception.BrokerApiException;
import com.tradex.flashtrade.exception.BrokerHttpResponseException;
import com.tradex.flashtrade.exception.BrokerResponseException;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.dao.DataAccessException;
import org.springframework.dao.EmptyResultDataAccessException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.Locale;

@Service
public class BrokerApiIncidentService {

    private static final Logger LOGGER = LoggerFactory.getLogger(BrokerApiIncidentService.class);
    private static final String INCIDENT_EVENT = "BROKER_API_UNAVAILABLE";
    private static final String RECOVERY_EVENT = "BROKER_API_RECOVERED";
    private static final String COMPONENT = "BROKER_API";
    private static final int ENVIRONMENT_CACHE_SECONDS = 30;
    private static final int MAX_ENVIRONMENT_CACHE_ENTRIES = 4096;

    private final JdbcTemplate jdbc;
    private final NotificationService notificationService;
    private final int failureThreshold;
    private final long failureWindowSeconds;
    private final int recoverySuccessThreshold;
    private final long recoveryStabilitySeconds;
    private final ConcurrentHashMap<AccountKey, CachedEnvironment> environmentCache =
            new ConcurrentHashMap<>();

    public BrokerApiIncidentService(
            JdbcTemplate jdbc,
            NotificationService notificationService,
            @Value("${app.broker-availability.failure-threshold:3}") int failureThreshold,
            @Value("${app.broker-availability.failure-window-seconds:60}") long failureWindowSeconds,
            @Value("${app.broker-availability.recovery-success-threshold:5}") int recoverySuccessThreshold,
            @Value("${app.broker-availability.recovery-stability-seconds:120}") long recoveryStabilitySeconds) {
        if (failureThreshold < 1 || failureWindowSeconds < 1
                || recoverySuccessThreshold < 1 || recoveryStabilitySeconds < 1) {
            throw new IllegalArgumentException("Broker availability thresholds must be positive");
        }
        this.jdbc = jdbc;
        this.notificationService = notificationService;
        this.failureThreshold = failureThreshold;
        this.failureWindowSeconds = failureWindowSeconds;
        this.recoverySuccessThreshold = recoverySuccessThreshold;
        this.recoveryStabilitySeconds = recoveryStabilitySeconds;
    }

    public Optional<String> resolveEnvironment(String brokerName, String accountNumber) {
        if (brokerName == null || brokerName.isBlank() || accountNumber == null || accountNumber.isBlank()) {
            return Optional.empty();
        }

        String normalizedBroker = brokerName.trim().toUpperCase(Locale.ROOT);
        AccountKey key = new AccountKey(normalizedBroker, accountNumber);
        long nowMillis = System.currentTimeMillis();
        CachedEnvironment cached = environmentCache.get(key);
        if (cached != null && cached.expiresAtMillis() > nowMillis) {
            return Optional.of(cached.environment());
        }

        try {
            var environments = jdbc.queryForList(
                    """
                    SELECT COALESCE(NULLIF(UPPER(ba.api_environment), ''), 'UNKNOWN')
                    FROM t_broker_account ba
                    JOIN t_broker b ON b.id = ba.broker_id
                    WHERE ba.account_no = ?
                      AND (UPPER(b.broker_code) = ? OR UPPER(b.broker_name) = ?)
                    LIMIT 1
                    """,
                    String.class,
                    accountNumber,
                    normalizedBroker,
                    normalizedBroker);
            if (environments.isEmpty()) {
                return Optional.empty();
            }
            String environment = environments.getFirst();
            cacheEnvironment(key, environment, nowMillis);
            return Optional.of(environment);
        } catch (DataAccessException exception) {
            LOGGER.error("Unable to resolve broker environment for incident tracking broker={} errorType={}",
                    normalizedBroker, exception.getClass().getSimpleName());
            return Optional.empty();
        }
    }

    @Transactional(propagation = Propagation.REQUIRES_NEW)
    public void recordFailure(String brokerName, String environment, Throwable failure) {
        FailureCategory category = classifyFailure(failure);
        if (isMock(environment)) {
            return;
        }

        String broker = normalize(brokerName);
        String apiEnvironment = normalize(environment);
        if (category == null) {
            jdbc.update(
                    """
                    UPDATE t_broker_api_incident_state
                    SET recovery_success_count = 0, recovery_success_started_at = NULL
                    WHERE broker_name = ? AND api_environment = ? AND incident_open = 1
                    """,
                    broker,
                    apiEnvironment);
            return;
        }

        ensureIncidentRow(broker, apiEnvironment);
        Map<String, Object> state = jdbc.queryForMap(
                """
                SELECT incident_open, failure_count, recovery_success_count,
                       TIMESTAMPDIFF(SECOND, failure_window_started_at, UTC_TIMESTAMP(6))
                           AS failure_window_age_seconds
                FROM t_broker_api_incident_state
                WHERE broker_name = ? AND api_environment = ?
                FOR UPDATE
                """,
                broker,
                apiEnvironment);

        boolean incidentOpen = number(state, "incident_open").intValue() != 0;
        int failureCount = number(state, "failure_count").intValue();
        if (incidentOpen) {
            jdbc.update(
                    """
                    UPDATE t_broker_api_incident_state
                    SET recovery_success_count = 0, recovery_success_started_at = NULL,
                        last_failure_category = ?,
                        last_failure_at = UTC_TIMESTAMP(6)
                    WHERE broker_name = ? AND api_environment = ?
                    """,
                    category.name(),
                    broker,
                    apiEnvironment);
            return;
        }

        Number windowAge = (Number) state.get("failure_window_age_seconds");
        int nextFailureCount = windowAge == null || windowAge.longValue() >= failureWindowSeconds
                ? 1
                : failureCount + 1;
        if (nextFailureCount >= failureThreshold) {
            openIncident(broker, apiEnvironment, category, nextFailureCount);
        } else {
            jdbc.update(
                    """
                    UPDATE t_broker_api_incident_state
                    SET failure_count = ?,
                        failure_window_started_at = CASE
                            WHEN ? = 1 THEN UTC_TIMESTAMP(6)
                            ELSE failure_window_started_at
                        END,
                        last_failure_category = ?, last_failure_at = UTC_TIMESTAMP(6)
                    WHERE broker_name = ? AND api_environment = ?
                    """,
                    nextFailureCount,
                    nextFailureCount,
                    category.name(),
                    broker,
                    apiEnvironment);
        }
    }

    @Transactional(propagation = Propagation.REQUIRES_NEW)
    public void recordSuccess(String brokerName, String environment) {
        if (isMock(environment)) {
            return;
        }

        String broker = normalize(brokerName);
        String apiEnvironment = normalize(environment);
        try {
            Map<String, Object> state = jdbc.queryForMap(
                    """
                    SELECT incident_open, recovery_success_count, outage_notification_campaign_id,
                           TIMESTAMPDIFF(SECOND, recovery_success_started_at, UTC_TIMESTAMP(6))
                               AS recovery_success_age_seconds
                    FROM t_broker_api_incident_state
                    WHERE broker_name = ? AND api_environment = ?
                    FOR UPDATE
                    """,
                    broker,
                    apiEnvironment);
            if (number(state, "incident_open").intValue() == 0) {
                return;
            }

            int successfulCalls = number(state, "recovery_success_count").intValue();
            Number recoveryAge = (Number) state.get("recovery_success_age_seconds");
            if (successfulCalls == 0 || recoveryAge == null) {
                jdbc.update(
                        """
                        UPDATE t_broker_api_incident_state
                        SET recovery_success_count = 1,
                            recovery_success_started_at = UTC_TIMESTAMP(6)
                        WHERE broker_name = ? AND api_environment = ?
                        """,
                        broker,
                        apiEnvironment);
                return;
            }

            int nextSuccessCount = Math.min(successfulCalls + 1, recoverySuccessThreshold);
            if (nextSuccessCount < recoverySuccessThreshold
                    || recoveryAge.longValue() < recoveryStabilitySeconds) {
                jdbc.update(
                        """
                        UPDATE t_broker_api_incident_state
                        SET recovery_success_count = ?
                        WHERE broker_name = ? AND api_environment = ?
                        """,
                        nextSuccessCount,
                        broker,
                        apiEnvironment);
                return;
            }

            notificationService.notifyBrokerApiRecovered(
                    broker,
                    apiEnvironment,
                    nullableLong(state, "outage_notification_campaign_id"));
            String resource = incidentResource(broker, apiEnvironment);
            jdbc.update(
                    """
                    UPDATE system_event_log
                    SET resolved = 1, resolved_at = UTC_TIMESTAMP(6),
                        resolution_note = '券商 API 连续成功，系统已自动恢复'
                    WHERE event_type = ? AND related_resource = ? AND resolved = 0
                    """,
                    INCIDENT_EVENT,
                    resource);
            jdbc.update(
                    """
                    INSERT INTO system_event_log
                        (event_type, severity, component, message, related_resource,
                         created_at, resolved, resolved_at, resolution_note)
                    VALUES (?, 'LOW', ?, ?, ?, UTC_TIMESTAMP(6), 1,
                            UTC_TIMESTAMP(6), '连续成功请求确认恢复')
                    """,
                    RECOVERY_EVENT,
                    COMPONENT,
                    "券商 API 已恢复，自动故障通知已关闭",
                    resource);
            jdbc.update(
                    """
                    UPDATE t_broker_api_incident_state
                    SET incident_open = 0, failure_count = 0,
                        failure_window_started_at = NULL, recovery_success_count = 0,
                        recovery_success_started_at = NULL,
                        recovered_at = UTC_TIMESTAMP(6), outage_notification_campaign_id = NULL
                    WHERE broker_name = ? AND api_environment = ?
                    """,
                    broker,
                    apiEnvironment);
            LOGGER.info("Broker API incident recovered broker={} environment={}", broker, apiEnvironment);
        } catch (EmptyResultDataAccessException exception) {
            return;
        }
    }

    static FailureCategory classifyFailure(Throwable failure) {
        Set<Throwable> visited = java.util.Collections.newSetFromMap(new java.util.IdentityHashMap<>());
        Throwable current = failure;
        while (current != null && visited.add(current)) {
            if (current instanceof BrokerHttpResponseException brokerException
                    && isServerError(brokerException.getStatusCode())) {
                return FailureCategory.UPSTREAM_5XX;
            }
            if (current instanceof BrokerResponseException brokerException
                    && isServerError(brokerException.getHttpStatus())) {
                return FailureCategory.UPSTREAM_5XX;
            }
            current = current.getCause();
        }
        return null;
    }

    private static boolean isServerError(int statusCode) {
        return statusCode >= 500 && statusCode < 600;
    }

    private void openIncident(
            String broker,
            String environment,
            FailureCategory category,
            int failureCount) {
        String resource = incidentResource(broker, environment);
        jdbc.update(
                """
                INSERT INTO system_event_log
                    (event_type, severity, component, message, related_resource, created_at, resolved)
                VALUES (?, 'HIGH', ?, ?, ?, UTC_TIMESTAMP(6), 0)
                """,
                INCIDENT_EVENT,
                COMPONENT,
                "券商 API 连续出现临时故障，已达到故障确认阈值"
                        + "（failure_count=" + failureCount + ", category=" + category.name() + "）",
                resource);
        Long notificationCampaignId =
                notificationService.notifyBrokerApiUnavailable(broker, environment);
        jdbc.update(
                """
                UPDATE t_broker_api_incident_state
                SET incident_open = 1, failure_count = ?, recovery_success_count = 0,
                    last_failure_category = ?, incident_started_at = UTC_TIMESTAMP(6),
                    last_failure_at = UTC_TIMESTAMP(6), recovered_at = NULL,
                    recovery_success_started_at = NULL, outage_notification_campaign_id = ?
                WHERE broker_name = ? AND api_environment = ?
                """,
                failureCount,
                category.name(),
                notificationCampaignId,
                broker,
                environment);
        LOGGER.error("Broker API incident opened broker={} environment={} category={} failureCount={}",
                broker, environment, category.name(), failureCount);
    }

    private void ensureIncidentRow(String broker, String environment) {
        jdbc.update(
                """
                INSERT INTO t_broker_api_incident_state
                    (broker_name, api_environment, incident_open, failure_count,
                     recovery_success_count, updated_at)
                VALUES (?, ?, 0, 0, 0, UTC_TIMESTAMP(6))
                ON DUPLICATE KEY UPDATE broker_name = VALUES(broker_name)
                """,
                broker,
                environment);
    }

    private void cacheEnvironment(AccountKey key, String environment, long nowMillis) {
        if (environmentCache.size() >= MAX_ENVIRONMENT_CACHE_ENTRIES) {
            environmentCache.entrySet().removeIf(entry -> entry.getValue().expiresAtMillis() <= nowMillis);
            if (environmentCache.size() >= MAX_ENVIRONMENT_CACHE_ENTRIES) {
                environmentCache.clear();
            }
        }
        environmentCache.put(
                key,
                new CachedEnvironment(environment, nowMillis + ENVIRONMENT_CACHE_SECONDS * 1000L));
    }

    private static Number number(Map<String, Object> row, String column) {
        Object value = row.get(column);
        return value instanceof Number number ? number : 0;
    }

    private static Long nullableLong(Map<String, Object> row, String column) {
        Object value = row.get(column);
        return value instanceof Number number ? number.longValue() : null;
    }

    private static boolean isMock(String environment) {
        return environment != null && "MOCK".equalsIgnoreCase(environment.trim());
    }

    private static String normalize(String value) {
        return value == null ? "UNKNOWN" : value.trim().toUpperCase(Locale.ROOT);
    }

    private static String incidentResource(String broker, String environment) {
        return broker + ":" + environment;
    }

    enum FailureCategory {
        UPSTREAM_5XX
    }

    private record AccountKey(String brokerName, String accountNumber) {}

    private record CachedEnvironment(String environment, long expiresAtMillis) {}
}
