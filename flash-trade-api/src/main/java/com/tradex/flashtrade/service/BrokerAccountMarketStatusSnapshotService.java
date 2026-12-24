package com.tradex.flashtrade.service;

import com.tradex.flashtrade.broker.dto.OrderValidityWindow;
import com.tradex.flashtrade.entity.BrokerAccountMarketStatusSnapshot;
import com.tradex.flashtrade.repository.BrokerAccountMarketStatusSnapshotRepository;
import java.time.LocalDateTime;
import java.util.Locale;
import java.util.Optional;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class BrokerAccountMarketStatusSnapshotService {

    private final BrokerAccountMarketStatusSnapshotRepository repository;

    public BrokerAccountMarketStatusSnapshotService(
            BrokerAccountMarketStatusSnapshotRepository repository) {
        this.repository = repository;
    }

    @Transactional(readOnly = true)
    public Optional<BrokerAccountMarketStatusSnapshot> find(Long brokerAccountId) {
        return repository.findByBrokerAccountId(brokerAccountId);
    }

    @Transactional
    public BrokerAccountMarketStatusSnapshot save(
            Long brokerAccountId,
            String sourceEnvironment,
            OrderValidityWindow marketWindow) {
        BrokerAccountMarketStatusSnapshot snapshot = repository
                .findByBrokerAccountId(brokerAccountId)
                .orElseGet(BrokerAccountMarketStatusSnapshot::new);
        snapshot.setBrokerAccountId(brokerAccountId);
        snapshot.setMarketWindow(marketWindow);
        snapshot.setSourceEnvironment(normalizeEnvironment(sourceEnvironment));
        snapshot.setSnapshotAt(LocalDateTime.now());
        return repository.save(snapshot);
    }

    private String normalizeEnvironment(String environment) {
        return environment == null || environment.isBlank()
                ? null : environment.trim().toUpperCase(Locale.ROOT);
    }
}
