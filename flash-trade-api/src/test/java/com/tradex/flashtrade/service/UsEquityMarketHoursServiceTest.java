package com.tradex.flashtrade.service;

import static org.assertj.core.api.Assertions.assertThat;

import com.tradex.flashtrade.broker.dto.OrderValidityWindow;
import com.tradex.flashtrade.broker.tastytrade.dto.TastytradeCurrentEquitiesSession;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalTime;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.time.ZonedDateTime;
import org.junit.jupiter.api.Test;

class UsEquityMarketHoursServiceTest {

    private static final ZoneId MARKET_ZONE = ZoneId.of("America/New_York");

    @Test
    void classifiesBrokerSessionBoundariesAndEarlyCloseTimes() {
        var tradingDay = session("2026-12-11", "04:00", "09:30", "16:00", "20:00");
        var nextTradingDay = session("2026-12-14", "04:00", "09:30", "16:00", "20:00");

        assertThat(window("2026-12-11", "04:00", tradingDay, null, nextTradingDay))
                .isEqualTo(OrderValidityWindow.PRE_MARKET);
        assertThat(window("2026-12-11", "09:29", tradingDay, null, nextTradingDay))
                .isEqualTo(OrderValidityWindow.PRE_MARKET);
        assertThat(window("2026-12-11", "09:30", tradingDay, null, nextTradingDay))
                .isEqualTo(OrderValidityWindow.REGULAR);
        assertThat(window("2026-12-11", "16:00", tradingDay, null, nextTradingDay))
                .isEqualTo(OrderValidityWindow.POST_MARKET);
        assertThat(window("2026-12-11", "20:00", tradingDay, null, nextTradingDay))
                .isEqualTo(OrderValidityWindow.UNAVAILABLE);

        var earlyClose = session("2026-12-24", "04:00", "09:30", "13:00", "17:00");
        var afterHoliday = session("2026-12-28", "04:00", "09:30", "16:00", "20:00");
        assertThat(window("2026-12-24", "12:59", earlyClose, null, afterHoliday))
                .isEqualTo(OrderValidityWindow.REGULAR);
        assertThat(window("2026-12-24", "13:00", earlyClose, null, afterHoliday))
                .isEqualTo(OrderValidityWindow.POST_MARKET);
        assertThat(window("2026-12-24", "17:00", earlyClose, null, afterHoliday))
                .isEqualTo(OrderValidityWindow.UNAVAILABLE);
    }

    @Test
    void recognizesOvernightOnlyWhenBrokerScheduleShowsNextMorningSession() {
        var thursday = session("2026-12-10", "04:00", "09:30", "16:00", "20:00");
        var friday = session("2026-12-11", "04:00", "09:30", "16:00", "20:00");
        assertThat(window("2026-12-10", "20:00", thursday, null, friday))
                .isEqualTo(OrderValidityWindow.OVERNIGHT);
        assertThat(window("2026-12-11", "03:59", friday, null, null))
                .isEqualTo(OrderValidityWindow.OVERNIGHT);
        assertThat(window("2026-12-11", "20:00", friday, null,
                session("2026-12-14", "04:00", "09:30", "16:00", "20:00")))
                .isEqualTo(OrderValidityWindow.UNAVAILABLE);
    }

    @Test
    void recognizesOvernightWhenBrokerSessionStartsLaterThanFourAm() {
        var monday = session("2026-12-14", "08:15", "09:30", "16:00", "20:00");

        assertThat(window("2026-12-14", "00:00", monday, null, null))
                .isEqualTo(OrderValidityWindow.OVERNIGHT);
        assertThat(window("2026-12-14", "03:59", monday, null, null))
                .isEqualTo(OrderValidityWindow.OVERNIGHT);
        assertThat(window("2026-12-14", "04:00", monday, null, null))
                .isEqualTo(OrderValidityWindow.PRE_MARKET);
    }

    @Test
    void appliesEasternDaylightSavingTimeToTheSameLocalMarketHours() {
        var monday = session("2026-06-15", "08:15", "09:30", "16:00", "20:00");

        assertThat(window("2026-06-14", "20:00", monday, null, null))
                .isEqualTo(OrderValidityWindow.OVERNIGHT);
        assertThat(window("2026-06-15", "03:59", monday, null, null))
                .isEqualTo(OrderValidityWindow.OVERNIGHT);
        assertThat(window("2026-06-15", "04:00", monday, null, null))
                .isEqualTo(OrderValidityWindow.PRE_MARKET);
        assertThat(window("2026-06-15", "09:30", monday, null, null))
                .isEqualTo(OrderValidityWindow.REGULAR);
    }

    @Test
    void resolvesOrderWindowByEasternClockWithoutBrokerSessionCalendar() {
        assertThat(orderWindow("2026-12-14", "01:00"))
                .isEqualTo(OrderValidityWindow.OVERNIGHT);
        assertThat(orderWindow("2026-12-14", "08:00"))
                .isEqualTo(OrderValidityWindow.PRE_MARKET);
        assertThat(orderWindow("2026-12-14", "12:00"))
                .isEqualTo(OrderValidityWindow.REGULAR);
        assertThat(orderWindow("2026-12-14", "18:00"))
                .isEqualTo(OrderValidityWindow.POST_MARKET);
        assertThat(orderWindow("2026-12-14", "21:00"))
                .isEqualTo(OrderValidityWindow.OVERNIGHT);
        assertThat(orderWindow("2026-06-14", "08:00"))
                .isEqualTo(OrderValidityWindow.UNAVAILABLE);
    }

    @Test
    void brokerCalendarLeavesFullHolidayClosedButAllowsNextValidOvernight() {
        var friday = session("2026-01-16", "04:00", "09:30", "16:00", "20:00");
        var thursday = session("2026-01-15", "04:00", "09:30", "16:00", "20:00");
        var tuesday = session("2026-01-20", "04:00", "09:30", "16:00", "20:00");

        assertThat(window("2026-01-19", "10:00", friday, thursday, tuesday))
                .isEqualTo(OrderValidityWindow.UNAVAILABLE);
        assertThat(window("2026-01-19", "20:00", friday, thursday, tuesday))
                .isEqualTo(OrderValidityWindow.OVERNIGHT);
        assertThat(window("2026-01-18", "20:00", friday, thursday, tuesday))
                .isEqualTo(OrderValidityWindow.UNAVAILABLE);
    }

    @Test
    void weekendIsClosedExceptForSundayOvernightSession() {
        var saturday = session("2026-12-19", "04:00", "09:30", "16:00", "20:00");
        var sunday = session("2026-12-20", "04:00", "09:30", "16:00", "20:00");
        var monday = session("2026-12-21", "04:00", "09:30", "16:00", "20:00");

        assertThat(window("2026-12-19", "12:00", saturday, null, null))
                .isEqualTo(OrderValidityWindow.UNAVAILABLE);
        assertThat(window("2026-12-20", "10:00", sunday, null, monday))
                .isEqualTo(OrderValidityWindow.UNAVAILABLE);
        assertThat(window("2026-12-20", "20:00", monday, null, null))
                .isEqualTo(OrderValidityWindow.OVERNIGHT);
        assertThat(orderWindow("2026-12-20", "12:00"))
                .isEqualTo(OrderValidityWindow.UNAVAILABLE);
        assertThat(orderWindow("2026-12-20", "20:00"))
                .isEqualTo(OrderValidityWindow.OVERNIGHT);
    }

    private OrderValidityWindow window(
            String date,
            String time,
            TastytradeCurrentEquitiesSession.Session current,
            TastytradeCurrentEquitiesSession.Session previous,
            TastytradeCurrentEquitiesSession.Session next) {
        Instant now = ZonedDateTime.of(
                LocalDate.parse(date), LocalTime.parse(time), MARKET_ZONE).toInstant();
        UsEquityMarketHoursService marketHours =
                new UsEquityMarketHoursService(Clock.fixed(now, ZoneOffset.UTC));
        return marketHours.resolve(
                new TastytradeCurrentEquitiesSession("Equity", current, previous, next));
    }

    private OrderValidityWindow orderWindow(String date, String time) {
        Instant now = ZonedDateTime.of(
                LocalDate.parse(date), LocalTime.parse(time), MARKET_ZONE).toInstant();
        UsEquityMarketHoursService marketHours =
                new UsEquityMarketHoursService(Clock.fixed(now, ZoneOffset.UTC));
        return marketHours.resolveCurrentWindowForOrder();
    }

    private TastytradeCurrentEquitiesSession.Session session(
            String date, String start, String open, String close, String closeExt) {
        return new TastytradeCurrentEquitiesSession.Session(
                instant(date, start), instant(date, open), instant(date, close),
                instant(date, closeExt));
    }

    private Instant instant(String date, String time) {
        return ZonedDateTime.of(LocalDate.parse(date), LocalTime.parse(time), MARKET_ZONE).toInstant();
    }
}
