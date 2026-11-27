package com.tradex.flashtrade.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import java.util.List;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.core.context.SecurityContextHolder;

import com.tradex.flashtrade.audit.AuditLogger;
import com.tradex.flashtrade.broker.tastytrade.TastytradeBrokerClient;
import com.tradex.flashtrade.config.BrokerMode;
import com.tradex.flashtrade.dto.admin.BrokerAccountCandidateDto;
import com.tradex.flashtrade.security.TenantScopeService;

class TastytradeAccountDiscoveryServiceTest {
    private final TastytradeBrokerClient brokerClient = mock(TastytradeBrokerClient.class);
    private final TenantScopeService tenantScopeService = mock(TenantScopeService.class);
    private final AuditLogger auditLogger = mock(AuditLogger.class);
    private final TastytradeAccountDiscoveryService service =
            new TastytradeAccountDiscoveryService(brokerClient, tenantScopeService, auditLogger);

    @AfterEach
    void clearSecurityContext() {
        SecurityContextHolder.clearContext();
    }

    @Test
    void discoveryRequiresPlatformScopeAndAuditsTheRead() {
        SecurityContextHolder.getContext().setAuthentication(
                new UsernamePasswordAuthenticationToken("platform-admin", "n/a",
                        List.of(new SimpleGrantedAuthority("ROLE_SUPER_ADMIN"))));
        var candidates = List.of(new BrokerAccountCandidateDto(
                "5WT00001", "Individual", "MARGIN", "owner"));
        when(brokerClient.getCustomerAccounts(BrokerMode.PRODUCTION)).thenReturn(candidates);

        assertThat(service.discoverAccounts()).isEqualTo(candidates);

        verify(tenantScopeService).requirePlatformAdmin();
        verify(brokerClient).getCustomerAccounts(BrokerMode.PRODUCTION);
        verify(auditLogger).logSystemEvent(
                "BROKER_ACCOUNT_DISCOVERY",
                "INFO",
                "TastytradeAccountDiscoveryService",
                "Tastytrade account discovery requested by platform admin platform-admin for mode PRODUCTION",
                null,
                null,
                null,
                "TASTYTRADE");
    }

    @Test
    void deniedPlatformScopeDoesNotCallTheBroker() {
        doThrow(new AccessDeniedException("forbidden"))
                .when(tenantScopeService).requirePlatformAdmin();

        assertThatThrownBy(service::discoverAccounts).isInstanceOf(AccessDeniedException.class);

        verifyNoInteractions(brokerClient, auditLogger);
    }
}
