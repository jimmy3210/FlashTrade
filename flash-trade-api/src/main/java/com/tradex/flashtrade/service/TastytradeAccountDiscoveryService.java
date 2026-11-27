package com.tradex.flashtrade.service;

import java.util.List;

import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.stereotype.Service;

import com.tradex.flashtrade.audit.AuditLogger;
import com.tradex.flashtrade.broker.tastytrade.TastytradeBrokerClient;
import com.tradex.flashtrade.config.BrokerMode;
import com.tradex.flashtrade.dto.admin.BrokerAccountCandidateDto;
import com.tradex.flashtrade.security.TenantScopeService;

@Service
public class TastytradeAccountDiscoveryService {
    private final TastytradeBrokerClient tastytradeBrokerClient;
    private final TenantScopeService tenantScopeService;
    private final AuditLogger auditLogger;

    public TastytradeAccountDiscoveryService(
            TastytradeBrokerClient tastytradeBrokerClient,
            TenantScopeService tenantScopeService,
            AuditLogger auditLogger) {
        this.tastytradeBrokerClient = tastytradeBrokerClient;
        this.tenantScopeService = tenantScopeService;
        this.auditLogger = auditLogger;
    }

    public List<BrokerAccountCandidateDto> discoverAccounts() {
        return discoverAccounts(BrokerMode.PRODUCTION);
    }

    public List<BrokerAccountCandidateDto> discoverAccounts(BrokerMode mode) {
        tenantScopeService.requirePlatformAdmin();
        String username = SecurityContextHolder.getContext().getAuthentication().getName();
        auditLogger.logSystemEvent(
                "BROKER_ACCOUNT_DISCOVERY",
                "INFO",
                "TastytradeAccountDiscoveryService",
                "Tastytrade account discovery requested by platform admin " + username
                        + " for mode " + mode.name(),
                null,
                null,
                null,
                "TASTYTRADE");
        return tastytradeBrokerClient.getCustomerAccounts(mode);
    }
}
