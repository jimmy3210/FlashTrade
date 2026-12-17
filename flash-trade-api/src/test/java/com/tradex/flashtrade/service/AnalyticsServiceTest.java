package com.tradex.flashtrade.service;

import com.tradex.flashtrade.dto.analytics.PnlRangeResponse;
import com.tradex.flashtrade.exception.BusinessException;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.RowMapper;

import java.time.LocalDate;
import java.time.YearMonth;
import java.time.ZoneId;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class AnalyticsServiceTest {

    private static final ZoneId SNAPSHOT_ZONE = ZoneId.of("America/New_York");

    @Mock
    private JdbcTemplate jdbc;

    private AnalyticsService analyticsService;

    @BeforeEach
    void setUp() {
        analyticsService = new AnalyticsService(jdbc, SNAPSHOT_ZONE.getId());
    }

    @Test
    void rejectsDatesOutsideTheLatestThreeCalendarMonths() {
        LocalDate today = LocalDate.now(SNAPSHOT_ZONE);
        LocalDate earliestAllowed = YearMonth.from(today).minusMonths(2).atDay(1);

        assertThatThrownBy(() ->
                analyticsService.getPnlRange(7L, earliestAllowed.minusDays(1), today))
                .isInstanceOf(BusinessException.class);
        verifyNoInteractions(jdbc);
    }

    @Test
    void rejectsReversedAndFutureDateRanges() {
        LocalDate today = LocalDate.now(SNAPSHOT_ZONE);

        assertThatThrownBy(() ->
                analyticsService.getPnlRange(7L, today, today.minusDays(1)))
                .isInstanceOf(BusinessException.class);
        assertThatThrownBy(() ->
                analyticsService.getPnlRange(7L, today, today.plusDays(1)))
                .isInstanceOf(BusinessException.class);
        verifyNoInteractions(jdbc);
    }

    @Test
    void rejectsMonthOffsetsOutsideTheLatestThreeMonths() {
        assertThatThrownBy(() -> analyticsService.getPnlMonth(7L, -1))
                .isInstanceOf(BusinessException.class);
        assertThatThrownBy(() -> analyticsService.getPnlMonth(7L, 3))
                .isInstanceOf(BusinessException.class);
        verifyNoInteractions(jdbc);
    }

    @Test
    void derivesCurrentMonthRangeFromTheSnapshotTimezone() {
        LocalDate today = LocalDate.now(SNAPSHOT_ZONE);
        LocalDate from = YearMonth.from(today).atDay(1);
        when(jdbc.query(
                anyString(),
                org.mockito.ArgumentMatchers.<RowMapper<PnlRangeResponse.DailyPnlSnapshot>>any(),
                eq(7L),
                eq(from),
                eq(today)))
                .thenReturn(List.of());

        PnlRangeResponse response = analyticsService.getPnlMonth(7L, 0);

        assertThat(response.from()).isEqualTo(from);
        assertThat(response.to()).isEqualTo(today);
    }

    @Test
    void scopesRangeQueryToTheAuthenticatedUsersBoundAccounts() {
        LocalDate today = LocalDate.now(SNAPSHOT_ZONE);
        LocalDate from = YearMonth.from(today).minusMonths(2).atDay(1);
        when(jdbc.query(
                anyString(),
                org.mockito.ArgumentMatchers.<RowMapper<PnlRangeResponse.DailyPnlSnapshot>>any(),
                eq(7L),
                eq(from),
                eq(today)))
                .thenReturn(List.of());

        PnlRangeResponse response = analyticsService.getPnlRange(7L, from, today);

        assertThat(response.data()).isEmpty();
        ArgumentCaptor<String> sql = ArgumentCaptor.forClass(String.class);
        verify(jdbc).query(
                sql.capture(),
                org.mockito.ArgumentMatchers.<RowMapper<PnlRangeResponse.DailyPnlSnapshot>>any(),
                eq(7L),
                eq(from),
                eq(today));
        assertThat(sql.getValue())
                .contains("t_user_broker_account_binding")
                .contains("binding.user_id = ?")
                .contains("LOWER(b.broker_code) = LOWER(a.broker_name)");
    }
}
