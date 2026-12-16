package com.tradex.flashtrade.mock.service;

import java.util.Optional;

public interface MockAccountStateStore {

    Optional<String> findState(String brokerName, String accountId);

    void saveState(String brokerName, String accountId, String stateJson);
}
