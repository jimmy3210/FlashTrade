package com.tradex.flashtrade.dto.portfolio;

import java.time.Instant;
import java.util.List;

public class PositionPushMessage {

    private final String type = "POSITION_UPDATE";
    private final Long brokerAccountId;
    private final List<PositionResponse> data;
    private final Instant timestamp;

    public PositionPushMessage(Long brokerAccountId, List<PositionResponse> data) {
        this.brokerAccountId = brokerAccountId;
        this.data      = data;
        this.timestamp = Instant.now();
    }

    public String getType()                   { return type; }
    public Long getBrokerAccountId()          { return brokerAccountId; }
    public List<PositionResponse> getData()   { return data; }
    public Instant getTimestamp()             { return timestamp; }
}
