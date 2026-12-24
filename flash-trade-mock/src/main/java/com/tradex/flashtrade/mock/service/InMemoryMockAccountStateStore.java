package com.tradex.flashtrade.mock.service;

import java.util.Map;
import java.util.Optional;
import java.util.concurrent.ConcurrentHashMap;

final class InMemoryMockAccountStateStore implements MockAccountStateStore {

    private final Map<AccountKey, String> states = new ConcurrentHashMap<>();

    @Override
    public Optional<String> findState(String brokerName, String accountId) {
        return Optional.ofNullable(states.get(new AccountKey(brokerName, accountId)));
    }

    @Override
    public void saveState(String brokerName, String accountId, String stateJson) {
        states.put(new AccountKey(brokerName, accountId), stateJson);
    }

    private record AccountKey(String brokerName, String accountId) {}
}
