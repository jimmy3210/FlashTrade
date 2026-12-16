package com.tradex.flashtrade.broker.tastytrade;

import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.timeout;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.List;

import org.junit.jupiter.api.Test;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.tradex.flashtrade.config.BrokerMode;
import com.tradex.flashtrade.config.BrokerSyncProperties;
import com.tradex.flashtrade.config.BrokerSyncProperties.AccountMapping;
import com.tradex.flashtrade.dto.admin.BrokerAccountDto;
import com.tradex.flashtrade.service.BrokerConfigService;
import com.tradex.flashtrade.service.BrokerAccountService;
import com.tradex.flashtrade.service.BrokerService;
import com.tradex.flashtrade.service.BrokerSyncService;

class TastytradeAccountStreamServiceTest {

    @Test
    void mockModeDoesNotStartAccountStreamer() {
        BrokerSyncProperties syncProperties = new BrokerSyncProperties();
        AccountMapping mapping = new AccountMapping();
        mapping.setUserId(12L);
        mapping.setBrokerName("TASTYTRADE");
        mapping.setAccountId("sandbox-account");
        syncProperties.setAccounts(List.of(mapping));

        BrokerConfigService configService = mock(BrokerConfigService.class);
        when(configService.getEffectiveMode("TASTYTRADE")).thenReturn(BrokerMode.MOCK);
        TastytradeTokenService tokenService = mock(TastytradeTokenService.class);
        TastytradeAccountStreamService service = new TastytradeAccountStreamService(
                tokenService,
                new com.tradex.flashtrade.broker.tastytrade.config.TastytradeProperties(),
                syncProperties,
                configService,
                mock(BrokerService.class),
                mock(BrokerSyncService.class),
                new ObjectMapper(),
                true);
        try {
            service.start();

            assertFalse(service.isEnabled());
            org.mockito.Mockito.verifyNoInteractions(tokenService);
        } finally {
            service.stop();
        }
    }

    @Test
    void mixedAccountEnvironmentsDoNotStartAccountStreamer() {
        BrokerSyncProperties syncProperties = new BrokerSyncProperties();
        AccountMapping sandboxMapping = new AccountMapping();
        sandboxMapping.setUserId(12L);
        sandboxMapping.setBrokerName("TASTYTRADE");
        sandboxMapping.setAccountId("sandbox-account");
        AccountMapping liveMapping = new AccountMapping();
        liveMapping.setUserId(13L);
        liveMapping.setBrokerName("TASTYTRADE");
        liveMapping.setAccountId("live-account");
        syncProperties.setAccounts(List.of(sandboxMapping, liveMapping));

        BrokerConfigService configService = mock(BrokerConfigService.class);
        BrokerAccountService accountService = mock(BrokerAccountService.class);
        when(accountService.getTastytradeModeForAccount("sandbox-account")).thenReturn(BrokerMode.SANDBOX);
        when(accountService.getTastytradeModeForAccount("live-account")).thenReturn(BrokerMode.PRODUCTION);
        TastytradeTokenService tokenService = mock(TastytradeTokenService.class);
        TastytradeAccountStreamService service = new TastytradeAccountStreamService(
                tokenService,
                new com.tradex.flashtrade.broker.tastytrade.config.TastytradeProperties(),
                syncProperties,
                configService,
                mock(BrokerService.class),
                mock(BrokerSyncService.class),
                new ObjectMapper(),
                accountService,
                true);
        try {
            assertFalse(service.isEnabled());
            verifyNoInteractions(tokenService);
        } finally {
            service.stop();
        }
    }

    @Test
    void filledOrderNotificationEvictsCacheAndRequestsPositionRefresh() throws Exception {
        BrokerSyncProperties syncProperties = new BrokerSyncProperties();
        AccountMapping mapping = new AccountMapping();
        mapping.setUserId(12L);
        mapping.setBrokerName("TASTYTRADE");
        mapping.setAccountId("sandbox-account");
        syncProperties.setAccounts(List.of(mapping));

        BrokerConfigService configService = mock(BrokerConfigService.class);
        when(configService.getEffectiveMode("TASTYTRADE")).thenReturn(BrokerMode.SANDBOX);
        BrokerService brokerService = mock(BrokerService.class);
        BrokerSyncService brokerSyncService = mock(BrokerSyncService.class);
        TastytradeAccountStreamService service = new TastytradeAccountStreamService(
                mock(TastytradeTokenService.class),
                new com.tradex.flashtrade.broker.tastytrade.config.TastytradeProperties(),
                syncProperties,
                configService,
                brokerService,
                brokerSyncService,
                new ObjectMapper(),
                true);
        try {
            service.handleNotification(new ObjectMapper().readTree("""
                    {"type":"Order","data":{"account-number":"sandbox-account","status":"Live",
                      "legs":[{"fills":[{"quantity":1}]}]}}
                    """));

            verify(brokerService, timeout(3000))
                    .evictAccountCache("TASTYTRADE", "sandbox-account");
            verify(brokerSyncService, timeout(3000)).requestTastytradePositionRefresh(mapping);
        } finally {
            service.stop();
        }
    }

    @Test
    void boundFilledOrderNotificationUsesDatabaseMapping() throws Exception {
        BrokerSyncProperties syncProperties = new BrokerSyncProperties();
        syncProperties.setEnabled(true);
        BrokerAccountDto account = new BrokerAccountDto();
        account.setId(101L);
        account.setCurrentBindingUserId(12L);
        account.setAccountNo("bound-account");
        account.setBrokerCode("TASTYTRADE");

        BrokerConfigService configService = mock(BrokerConfigService.class);
        BrokerAccountService accountService = mock(BrokerAccountService.class);
        when(accountService.getActiveBoundTastytradeAccountsForSync())
                .thenReturn(List.of(account));
        when(accountService.getTastytradeModeForAccount("bound-account"))
                .thenReturn(BrokerMode.SANDBOX);
        TastytradeTokenService tokenService = mock(TastytradeTokenService.class);
        when(tokenService.credentialsMatch(List.of("bound-account"), BrokerMode.SANDBOX))
                .thenReturn(true);
        BrokerService brokerService = mock(BrokerService.class);
        BrokerSyncService brokerSyncService = mock(BrokerSyncService.class);
        TastytradeAccountStreamService service = new TastytradeAccountStreamService(
                tokenService,
                new com.tradex.flashtrade.broker.tastytrade.config.TastytradeProperties(),
                syncProperties,
                configService,
                brokerService,
                brokerSyncService,
                new ObjectMapper(),
                accountService,
                true);
        try {
            assertTrue(service.isEnabled());
            service.handleNotification(new ObjectMapper().readTree("""
                    {"type":"Order","data":{"account-number":"bound-account","status":"Filled"}}
                    """));

            verify(brokerService, timeout(3000))
                    .evictAccountCache("TASTYTRADE", "bound-account");
            verify(brokerSyncService, timeout(3000)).requestTastytradePositionRefresh(
                    org.mockito.ArgumentMatchers.argThat(mapping ->
                            mapping.getUserId().equals(12L)
                                    && mapping.getBrokerAccountId().equals(101L)));
        } finally {
            service.stop();
        }
    }

    @Test
    void notificationForUnconfiguredAccountIsIgnored() throws Exception {
        BrokerSyncProperties syncProperties = new BrokerSyncProperties();
        BrokerConfigService configService = mock(BrokerConfigService.class);
        when(configService.getEffectiveMode("TASTYTRADE")).thenReturn(BrokerMode.SANDBOX);
        BrokerService brokerService = mock(BrokerService.class);
        BrokerSyncService brokerSyncService = mock(BrokerSyncService.class);
        TastytradeAccountStreamService service = new TastytradeAccountStreamService(
                mock(TastytradeTokenService.class),
                new com.tradex.flashtrade.broker.tastytrade.config.TastytradeProperties(),
                syncProperties,
                configService,
                brokerService,
                brokerSyncService,
                new ObjectMapper(),
                true);
        try {
            service.handleNotification(new ObjectMapper().readTree("""
                    {"type":"Order","data":{"account-number":"foreign-account","status":"Filled"}}
                    """));

            org.mockito.Mockito.verifyNoInteractions(brokerService, brokerSyncService);
        } finally {
            service.stop();
        }
    }
}
