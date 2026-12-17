package com.tradex.flashtrade.broker.tastytrade.dto;

import java.time.Instant;

public record TastytradeCurrentEquitiesSession(
        String instrumentCollection,
        Session currentSession,
        Session previousSession,
        Session nextSession) {

    public record Session(
            Instant startAt,
            Instant openAt,
            Instant closeAt,
            Instant closeAtExt) {}
}
