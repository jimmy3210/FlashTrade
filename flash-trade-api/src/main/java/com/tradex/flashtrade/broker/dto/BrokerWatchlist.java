package com.tradex.flashtrade.broker.dto;

import java.util.List;

public record BrokerWatchlist(String name, List<String> symbols) {
    public BrokerWatchlist {
        symbols = List.copyOf(symbols);
    }
}
