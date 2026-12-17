package com.tradex.flashtrade.service;

import com.tradex.flashtrade.broker.dto.BrokerAccountSummary;
import com.tradex.flashtrade.entity.BrokerAccountBalanceSnapshot;
import com.tradex.flashtrade.repository.BrokerAccountBalanceSnapshotRepository;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDateTime;
import java.util.Optional;

@Service
public class BrokerAccountBalanceSnapshotService {

    private final BrokerAccountBalanceSnapshotRepository repository;

    public BrokerAccountBalanceSnapshotService(
            BrokerAccountBalanceSnapshotRepository repository) {
        this.repository = repository;
    }

    @Transactional(readOnly = true)
    public Optional<BrokerAccountBalanceSnapshot> find(Long brokerAccountId) {
        return repository.findByBrokerAccountId(brokerAccountId);
    }

    @Transactional
    public BrokerAccountBalanceSnapshot save(
            Long brokerAccountId, String sourceEnvironment, BrokerAccountSummary summary) {
        BrokerAccountBalanceSnapshot snapshot = repository.findByBrokerAccountId(brokerAccountId)
                .orElseGet(BrokerAccountBalanceSnapshot::new);
        snapshot.setBrokerAccountId(brokerAccountId);
        snapshot.setCashBalance(summary.getCashBalance());
        snapshot.setBuyingPower(summary.getBuyingPower());
        snapshot.setNetLiquidatingValue(summary.getNetLiquidatingValue());
        snapshot.setSourceEnvironment(normalizeEnvironment(sourceEnvironment));
        snapshot.setSnapshotAt(LocalDateTime.now());
        return repository.save(snapshot);
    }

    private String normalizeEnvironment(String environment) {
        return environment == null || environment.isBlank()
                ? null : environment.trim().toUpperCase(java.util.Locale.ROOT);
    }
}
