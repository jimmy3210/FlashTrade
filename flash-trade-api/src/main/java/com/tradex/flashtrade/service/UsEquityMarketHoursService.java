package com.tradex.flashtrade.service;

import com.tradex.flashtrade.broker.dto.OrderValidityWindow;
import com.tradex.flashtrade.broker.tastytrade.dto.TastytradeCurrentEquitiesSession;
import java.time.Clock;
import java.time.DayOfWeek;
import java.time.LocalDate;
import java.time.LocalTime;
import java.time.ZoneId;
import java.time.ZonedDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;

@Service
public class UsEquityMarketHoursService {

    private static final Logger log = LoggerFactory.getLogger(UsEquityMarketHoursService.class);
    private static final ZoneId MARKET_ZONE = ZoneId.of("America/New_York");
    private static final LocalTime OVERNIGHT_START = LocalTime.of(20, 0);
    private static final LocalTime PRE_MARKET_START = LocalTime.of(4, 0);

    private final Clock clock;

    @Autowired
    public UsEquityMarketHoursService() {
        this(Clock.systemUTC());
    }

    UsEquityMarketHoursService(Clock clock) {
        this.clock = clock;
    }

    public OrderValidityWindow resolve(TastytradeCurrentEquitiesSession session) {
        if (session == null || !"Equity".equals(session.instrumentCollection())) {
            throw new IllegalArgumentException("A Tastytrade equities session is required");
        }

        ZonedDateTime easternTime = clock.instant().atZone(MARKET_ZONE);
        if (isOutsideWeeklySessions(easternTime)) {
            return OrderValidityWindow.UNAVAILABLE;
        }

        List<TastytradeCurrentEquitiesSession.Session> sessions = sessions(session);
        LocalTime time = easternTime.toLocalTime();
        LocalDate tradingDate = easternTime.toLocalDate();
        OrderValidityWindow window = windowAt(time);
        if (!time.isBefore(OVERNIGHT_START)) {
            tradingDate = tradingDate.plusDays(1);
        }

        LocalDate brokerSessionDate = tradingDate;
        TastytradeCurrentEquitiesSession.Session marketSession = sessions.stream()
                .filter(candidate -> candidate.openAt().atZone(MARKET_ZONE)
                        .toLocalDate().equals(brokerSessionDate))
                .findFirst()
                .orElse(null);
        if (marketSession == null) {
            log.debug("Tastytrade market window resolved={} no_broker_session_for_date={} eastern_now={}",
                    OrderValidityWindow.UNAVAILABLE, tradingDate, easternTime);
            return OrderValidityWindow.UNAVAILABLE;
        }

        if (window == OrderValidityWindow.OVERNIGHT) {
            DayOfWeek overnightStartDay = time.isBefore(PRE_MARKET_START)
                    ? tradingDate.minusDays(1).getDayOfWeek()
                    : easternTime.getDayOfWeek();
            if (overnightStartDay == DayOfWeek.FRIDAY
                    || overnightStartDay == DayOfWeek.SATURDAY) {
                return OrderValidityWindow.UNAVAILABLE;
            }
            log.debug("Tastytrade market window resolved={} trading_date={} eastern_now={}",
                    window, tradingDate, easternTime);
            return window;
        }

        LocalTime closeTime = marketSession.closeAt().atZone(MARKET_ZONE).toLocalTime();
        if (time.isBefore(closeTime)) {
            log.debug("Tastytrade market window resolved={} trading_date={} eastern_now={}",
                    window, tradingDate, easternTime);
            return window;
        }

        LocalDate closeExtDate = marketSession.closeAtExt().atZone(MARKET_ZONE).toLocalDate();
        LocalTime closeExtTime = marketSession.closeAtExt().atZone(MARKET_ZONE).toLocalTime();
        if (closeExtDate.equals(tradingDate) && time.isBefore(closeExtTime)) {
            log.debug("Tastytrade market window resolved={} trading_date={} eastern_now={} "
                            + "early_close={}",
                    OrderValidityWindow.POST_MARKET, tradingDate, easternTime, closeTime);
            return OrderValidityWindow.POST_MARKET;
        }
        return OrderValidityWindow.UNAVAILABLE;
    }

    public OrderValidityWindow resolveCurrentWindowForOrder() {
        ZonedDateTime easternTime = clock.instant().atZone(MARKET_ZONE);
        return isOutsideWeeklySessions(easternTime)
                ? OrderValidityWindow.UNAVAILABLE
                : windowAt(easternTime.toLocalTime());
    }

    private boolean isOutsideWeeklySessions(ZonedDateTime easternTime) {
        DayOfWeek day = easternTime.getDayOfWeek();
        LocalTime time = easternTime.toLocalTime();
        return day == DayOfWeek.SATURDAY
                || (day == DayOfWeek.SUNDAY && time.isBefore(OVERNIGHT_START))
                || (day == DayOfWeek.FRIDAY && !time.isBefore(OVERNIGHT_START));
    }

    private OrderValidityWindow windowAt(LocalTime time) {
        if (!time.isBefore(OVERNIGHT_START) || time.isBefore(PRE_MARKET_START)) {
            return OrderValidityWindow.OVERNIGHT;
        }
        if (time.isBefore(LocalTime.of(9, 30))) {
            return OrderValidityWindow.PRE_MARKET;
        }
        if (time.isBefore(LocalTime.of(16, 0))) {
            return OrderValidityWindow.REGULAR;
        }
        return OrderValidityWindow.POST_MARKET;
    }

    private List<TastytradeCurrentEquitiesSession.Session> sessions(
            TastytradeCurrentEquitiesSession session) {
        List<TastytradeCurrentEquitiesSession.Session> sessions = new ArrayList<>();
        sessions.add(Objects.requireNonNull(session.currentSession()));
        if (session.previousSession() != null) {
            sessions.add(session.previousSession());
        }
        if (session.nextSession() != null) {
            sessions.add(session.nextSession());
        }
        return sessions;
    }
}
