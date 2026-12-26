package com.tradex.flashtrade.service;

import com.tradex.flashtrade.exception.BrokerApiException;
import com.tradex.flashtrade.exception.BrokerHttpResponseException;
import com.tradex.flashtrade.exception.BrokerResponseException;
import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.JdbcTemplate;

import java.net.SocketTimeoutException;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.contains;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class BrokerApiIncidentServiceTest {

    @Test
    void classifiesOnlyExplicitUpstreamServerErrorsAsUnavailable() {
        assertThat(BrokerApiIncidentService.classifyFailure(
                new BrokerHttpResponseException("TASTYTRADE", 503, "unavailable")))
                .isEqualTo(BrokerApiIncidentService.FailureCategory.UPSTREAM_5XX);
        assertThat(BrokerApiIncidentService.classifyFailure(
                new BrokerResponseException(
                        com.tradex.flashtrade.exception.ErrorCode.BROKER_UNAVAILABLE,
                        "TASTYTRADE",
                        503,
                        "unavailable",
                        null)))
                .isEqualTo(BrokerApiIncidentService.FailureCategory.UPSTREAM_5XX);
        assertThat(BrokerApiIncidentService.classifyFailure(
                new BrokerApiException("TASTYTRADE", 503, "locally generated error")))
                .isNull();
        assertThat(BrokerApiIncidentService.classifyFailure(
                new BrokerHttpResponseException("TASTYTRADE", 600, "invalid status")))
                .isNull();
        assertThat(BrokerApiIncidentService.classifyFailure(
                new BrokerResponseException(
                        com.tradex.flashtrade.exception.ErrorCode.TOO_MANY_REQUESTS,
                        "TASTYTRADE",
                        429,
                        "rate limited",
                        null)))
                .isNull();
        assertThat(BrokerApiIncidentService.classifyFailure(
                new BrokerApiException("TASTYTRADE", 429, "rate limited")))
                .isNull();
        assertThat(BrokerApiIncidentService.classifyFailure(
                new BrokerApiException("TASTYTRADE", 408, "request timeout")))
                .isNull();
        assertThat(BrokerApiIncidentService.classifyFailure(
                new RuntimeException(new SocketTimeoutException())))
                .isNull();
        assertThat(BrokerApiIncidentService.classifyFailure(
                new BrokerApiException("TASTYTRADE", 401, "unauthorized")))
                .isNull();
        assertThat(BrokerApiIncidentService.classifyFailure(
                new BrokerApiException("TASTYTRADE", 400, "invalid")))
                .isNull();
    }

    @Test
    void opensOneSystemEventAfterFailureThreshold() {
        JdbcTemplate jdbc = mock(JdbcTemplate.class);
        NotificationService notificationService = mock(NotificationService.class);
        BrokerApiIncidentService service =
                new BrokerApiIncidentService(jdbc, notificationService, 3, 60, 5, 120);
        when(jdbc.queryForMap(contains("TIMESTAMPDIFF"), eq("TASTYTRADE"), eq("LIVE")))
                .thenReturn(Map.of(
                        "incident_open", 0,
                        "failure_count", 2,
                        "recovery_success_count", 0,
                        "failure_window_age_seconds", 10));
        when(notificationService.notifyBrokerApiUnavailable("TASTYTRADE", "LIVE"))
                .thenReturn(73L);

        service.recordFailure(
                "TASTYTRADE",
                "LIVE",
                new BrokerHttpResponseException("TASTYTRADE", 503, "provider failure"));

        verify(jdbc).update(
                contains("INSERT INTO system_event_log"),
                eq("BROKER_API_UNAVAILABLE"),
                eq("BROKER_API"),
                anyString(),
                eq("TASTYTRADE:LIVE"));
        verify(jdbc).update(
                contains("SET incident_open = 1"),
                eq(3),
                eq("UPSTREAM_5XX"),
                eq(73L),
                eq("TASTYTRADE"),
                eq("LIVE"));
        verify(notificationService).notifyBrokerApiUnavailable("TASTYTRADE", "LIVE");
    }

    @Test
    void resolvesOutageAndWritesOneRecoveryEventAfterSuccessfulCalls() {
        JdbcTemplate jdbc = mock(JdbcTemplate.class);
        NotificationService notificationService = mock(NotificationService.class);
        BrokerApiIncidentService service =
                new BrokerApiIncidentService(jdbc, notificationService, 3, 60, 2, 120);
        when(jdbc.queryForMap(contains("SELECT incident_open, recovery_success_count"),
                eq("TASTYTRADE"), eq("LIVE")))
                .thenReturn(
                        Map.of(
                                "incident_open", 1,
                                "recovery_success_count", 1,
                                "recovery_success_age_seconds", 120,
                                "outage_notification_campaign_id", 73L),
                        Map.of("incident_open", 0, "recovery_success_count", 0));

        service.recordSuccess("TASTYTRADE", "LIVE");
        service.recordSuccess("TASTYTRADE", "LIVE");

        verify(jdbc).update(
                contains("SET resolved = 1"),
                eq("BROKER_API_UNAVAILABLE"),
                eq("TASTYTRADE:LIVE"));
        verify(jdbc).update(
                contains("INSERT INTO system_event_log"),
                eq("BROKER_API_RECOVERED"),
                eq("BROKER_API"),
                eq("券商 API 已恢复，自动故障通知已关闭"),
                eq("TASTYTRADE:LIVE"));
        verify(notificationService).notifyBrokerApiRecovered("TASTYTRADE", "LIVE", 73L);
    }

    @Test
    void requiresFiveSuccessesAndTwoStableMinutesBeforeRecovery() {
        JdbcTemplate jdbc = mock(JdbcTemplate.class);
        NotificationService notificationService = mock(NotificationService.class);
        BrokerApiIncidentService service =
                new BrokerApiIncidentService(jdbc, notificationService, 3, 60, 5, 120);
        when(jdbc.queryForMap(contains("recovery_success_age_seconds"),
                eq("TASTYTRADE"), eq("LIVE")))
                .thenReturn(
                        Map.of("incident_open", 1, "recovery_success_count", 0),
                        Map.of(
                                "incident_open", 1,
                                "recovery_success_count", 4,
                                "recovery_success_age_seconds", 119),
                        Map.of(
                                "incident_open", 1,
                                "recovery_success_count", 5,
                                "recovery_success_age_seconds", 120,
                                "outage_notification_campaign_id", 73L));

        service.recordSuccess("TASTYTRADE", "LIVE");
        service.recordSuccess("TASTYTRADE", "LIVE");
        verify(notificationService, org.mockito.Mockito.never())
                .notifyBrokerApiRecovered(anyString(), anyString(), org.mockito.ArgumentMatchers.any());

        service.recordSuccess("TASTYTRADE", "LIVE");

        verify(notificationService).notifyBrokerApiRecovered("TASTYTRADE", "LIVE", 73L);
        verify(jdbc).update(
                contains("SET recovery_success_count = 1"),
                eq("TASTYTRADE"),
                eq("LIVE"));
        verify(jdbc).update(
                contains("SET recovery_success_count = ?"),
                eq(5),
                eq("TASTYTRADE"),
                eq("LIVE"));
    }

    @Test
    void anyCallFailureResetsRecoveryStabilityWithoutOpeningAnIncident() {
        JdbcTemplate jdbc = mock(JdbcTemplate.class);
        NotificationService notificationService = mock(NotificationService.class);
        BrokerApiIncidentService service =
                new BrokerApiIncidentService(jdbc, notificationService, 3, 60, 5, 120);

        service.recordFailure(
                "TASTYTRADE",
                "LIVE",
                new BrokerApiException("TASTYTRADE", 401, "unauthorized"));

        verify(jdbc).update(
                contains("SET recovery_success_count = 0, recovery_success_started_at = NULL"),
                eq("TASTYTRADE"),
                eq("LIVE"));
        verify(notificationService, org.mockito.Mockito.never())
                .notifyBrokerApiUnavailable(anyString(), anyString());
    }
}
