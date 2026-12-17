package com.tradex.flashtrade.service;

import com.tradex.flashtrade.broker.dto.BrokerAccountSummary;
import com.tradex.flashtrade.config.BrokerSyncProperties;
import com.tradex.flashtrade.dto.admin.BrokerAccountDto;
import com.tradex.flashtrade.entity.BrokerAccountBalanceSnapshot;
import com.tradex.flashtrade.entity.BrokerSyncState;
import com.tradex.flashtrade.entity.BrokerSyncStatus;
import com.tradex.flashtrade.entity.BrokerSyncType;
import com.tradex.flashtrade.entity.User;
import com.tradex.flashtrade.exception.BrokerApiException;
import com.tradex.flashtrade.repository.UserRepository;
import org.junit.jupiter.api.Test;
import org.springframework.messaging.simp.SimpMessagingTemplate;
import org.springframework.messaging.simp.user.SimpUserRegistry;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.*;

class BrokerAccountBalanceSyncServiceTest {

    @Test
    void refreshRequestsAreCoalescedAndPersistTheBrokerSnapshot() {
        BrokerAccountService accountService = mock(BrokerAccountService.class);
        when(accountService.findActiveBoundTastytradeAccountForSync(12L, "account-12"))
                .thenReturn(Optional.of(boundAccount("SANDBOX")));
        BrokerService brokerService = mock(BrokerService.class);
        BrokerAccountBalanceSnapshotService snapshotService =
                mock(BrokerAccountBalanceSnapshotService.class);
        PortfolioSnapshotPersistenceService syncStateService =
                mock(PortfolioSnapshotPersistenceService.class);
        UserRepository userRepository = mock(UserRepository.class);
        SimpUserRegistry userRegistry = mock(SimpUserRegistry.class);
        SimpMessagingTemplate messagingTemplate = mock(SimpMessagingTemplate.class);
        List<Runnable> tasks = new ArrayList<>();
        User user = new User();
        user.setId(12L);
        user.setUserId("trader-12");
        when(brokerService.getAccountSummary("TASTYTRADE", "account-12"))
                .thenReturn(new BrokerAccountSummary(
                        "account-12", "TASTYTRADE",
                        new BigDecimal("125.50"), new BigDecimal("250.00"),
                        new BigDecimal("300.00")));
        when(userRepository.findById(12L)).thenReturn(Optional.of(user));
        BrokerAccountBalanceSyncService service = new BrokerAccountBalanceSyncService(
                enabledSyncProperties(),
                accountService,
                brokerService,
                snapshotService,
                mock(BrokerAccountMarketStatusSyncService.class),
                syncStateService,
                userRepository,
                userRegistry,
                messagingTemplate,
                tasks::add);

        service.requestRefresh(12L, 101L, "account-12", "TASTYTRADE", "SANDBOX");
        service.requestRefresh(12L, 101L, "account-12", "TASTYTRADE", "SANDBOX");

        assertThat(tasks).hasSize(1);
        tasks.getFirst().run();

        verify(brokerService).getAccountSummary("TASTYTRADE", "account-12");
        verify(snapshotService).save(
                eq(101L),
                eq("SANDBOX"),
                argThat(summary -> summary != null
                        && summary.getCashBalance().compareTo(new BigDecimal("125.50")) == 0
                        && summary.getBuyingPower().compareTo(new BigDecimal("250.00")) == 0));
        verify(syncStateService).markSuccess(101L, BrokerSyncType.BALANCES);
        verify(messagingTemplate).convertAndSendToUser(
                "trader-12",
                "/queue/account-summary",
                java.util.Map.of("type", "ACCOUNT_SUMMARY_UPDATED"));
    }

    @Test
    void failedRefreshKeepsTheLastSnapshotAndMarksItStale() {
        BrokerService brokerService = mock(BrokerService.class);
        BrokerAccountBalanceSnapshotService snapshotService =
                mock(BrokerAccountBalanceSnapshotService.class);
        PortfolioSnapshotPersistenceService syncStateService =
                mock(PortfolioSnapshotPersistenceService.class);
        UserRepository userRepository = mock(UserRepository.class);
        User user = new User();
        user.setId(12L);
        user.setUserId("trader-12");
        when(userRepository.findById(12L)).thenReturn(Optional.of(user));
        BrokerAccountBalanceSnapshot previous = new BrokerAccountBalanceSnapshot();
        previous.setBrokerAccountId(101L);
        previous.setCashBalance(new BigDecimal("125.50"));
        previous.setBuyingPower(new BigDecimal("250.00"));
        previous.setNetLiquidatingValue(new BigDecimal("300.00"));
        previous.setSourceEnvironment("LIVE");
        previous.setSnapshotAt(LocalDateTime.now().minusMinutes(2));
        when(snapshotService.find(101L)).thenReturn(Optional.of(previous));
        BrokerSyncState failedState = new BrokerSyncState();
        failedState.setStatus(BrokerSyncStatus.FAILED);
        when(syncStateService.getSyncState(101L, BrokerSyncType.BALANCES))
                .thenReturn(Optional.of(failedState));
        when(brokerService.getAccountSummary("TASTYTRADE", "account-12"))
                .thenThrow(new IllegalStateException("broker unavailable"));
        BrokerAccountService accountService = mock(BrokerAccountService.class);
        when(accountService.findActiveBoundTastytradeAccountForSync(12L, "account-12"))
                .thenReturn(Optional.of(boundAccount("LIVE")));
        BrokerAccountBalanceSyncService service = new BrokerAccountBalanceSyncService(
                enabledSyncProperties(),
                accountService,
                brokerService,
                snapshotService,
                mock(BrokerAccountMarketStatusSyncService.class),
                syncStateService,
                userRepository,
                mock(SimpUserRegistry.class),
                mock(SimpMessagingTemplate.class),
                Runnable::run);

        BrokerAccountSummary result = service.getCurrentSummary(
                12L, 101L, "account-12", "TASTYTRADE", "LIVE");

        assertThat(result.getCashBalance()).isEqualByComparingTo("125.50");
        assertThat(result.getBuyingPower()).isEqualByComparingTo("250.00");
        assertThat(result.isStale()).isTrue();
        assertThat(result.getSyncStatus()).isEqualTo("FAILED");
        verify(snapshotService, never()).save(anyLong(), anyString(), any());
        verify(syncStateService).markFailed(
                eq(101L), eq(BrokerSyncType.BALANCES), any(IllegalStateException.class));
    }

    @Test
    void incompleteBalanceResponseDoesNotReplaceTheExistingSnapshot() {
        BrokerService brokerService = mock(BrokerService.class);
        BrokerAccountBalanceSnapshotService snapshotService =
                mock(BrokerAccountBalanceSnapshotService.class);
        PortfolioSnapshotPersistenceService syncStateService =
                mock(PortfolioSnapshotPersistenceService.class);
        UserRepository userRepository = mock(UserRepository.class);
        User user = new User();
        user.setId(12L);
        user.setUserId("trader-12");
        when(userRepository.findById(12L)).thenReturn(Optional.of(user));
        BrokerAccountService accountService = mock(BrokerAccountService.class);
        when(accountService.findActiveBoundTastytradeAccountForSync(12L, "account-12"))
                .thenReturn(Optional.of(boundAccount("LIVE")));
        when(brokerService.getAccountSummary("TASTYTRADE", "account-12"))
                .thenReturn(new BrokerAccountSummary(
                        "account-12", "TASTYTRADE", null,
                        new BigDecimal("250.00"), new BigDecimal("300.00")));
        BrokerAccountBalanceSyncService service = new BrokerAccountBalanceSyncService(
                enabledSyncProperties(),
                accountService,
                brokerService,
                snapshotService,
                mock(BrokerAccountMarketStatusSyncService.class),
                syncStateService,
                userRepository,
                mock(SimpUserRegistry.class),
                mock(SimpMessagingTemplate.class),
                Runnable::run);

        service.requestRefresh(12L, 101L, "account-12", "TASTYTRADE", "LIVE");

        verify(snapshotService, never()).save(anyLong(), anyString(), any());
        verify(syncStateService).markFailed(
                eq(101L), eq(BrokerSyncType.BALANCES), any(BrokerApiException.class));
    }

    @Test
    void firstSummaryRequestPersistsInitialSnapshotBeforeReturningIt() {
        BrokerAccountService accountService = mock(BrokerAccountService.class);
        when(accountService.findActiveBoundTastytradeAccountForSync(12L, "account-12"))
                .thenReturn(Optional.of(boundAccount("SANDBOX")));
        BrokerService brokerService = mock(BrokerService.class);
        when(brokerService.getAccountSummary("TASTYTRADE", "account-12"))
                .thenReturn(new BrokerAccountSummary(
                        "account-12", "TASTYTRADE",
                        new BigDecimal("125.50"), new BigDecimal("250.00"),
                        new BigDecimal("300.00")));
        BrokerAccountBalanceSnapshotService snapshotService =
                mock(BrokerAccountBalanceSnapshotService.class);
        BrokerAccountBalanceSnapshot persisted = new BrokerAccountBalanceSnapshot();
        persisted.setBrokerAccountId(101L);
        persisted.setCashBalance(new BigDecimal("125.50"));
        persisted.setBuyingPower(new BigDecimal("250.00"));
        persisted.setNetLiquidatingValue(new BigDecimal("300.00"));
        persisted.setSourceEnvironment("SANDBOX");
        persisted.setSnapshotAt(LocalDateTime.now());
        when(snapshotService.find(101L)).thenReturn(Optional.empty());
        when(snapshotService.save(eq(101L), eq("SANDBOX"), any())).thenReturn(persisted);
        PortfolioSnapshotPersistenceService syncStateService =
                mock(PortfolioSnapshotPersistenceService.class);
        UserRepository userRepository = mock(UserRepository.class);
        User user = new User();
        user.setId(12L);
        user.setUserId("trader-12");
        when(userRepository.findById(12L)).thenReturn(Optional.of(user));
        BrokerAccountBalanceSyncService service = new BrokerAccountBalanceSyncService(
                enabledSyncProperties(),
                accountService,
                brokerService,
                snapshotService,
                mock(BrokerAccountMarketStatusSyncService.class),
                syncStateService,
                userRepository,
                mock(SimpUserRegistry.class),
                mock(SimpMessagingTemplate.class),
                Runnable::run);

        BrokerAccountSummary result = service.getCurrentSummary(
                12L, 101L, "account-12", "TASTYTRADE", "SANDBOX");

        assertThat(result.getCashBalance()).isEqualByComparingTo("125.50");
        assertThat(result.getBuyingPower()).isEqualByComparingTo("250.00");
        verify(snapshotService).save(eq(101L), eq("SANDBOX"), any());
        verify(syncStateService).markSuccess(101L, BrokerSyncType.BALANCES);
    }

    @Test
    void incompleteInitialSummaryFailsWithoutReturningOrPersistingNullBalances() {
        BrokerAccountService accountService = mock(BrokerAccountService.class);
        when(accountService.findActiveBoundTastytradeAccountForSync(12L, "account-12"))
                .thenReturn(Optional.of(boundAccount("SANDBOX")));
        BrokerService brokerService = mock(BrokerService.class);
        when(brokerService.getAccountSummary("TASTYTRADE", "account-12"))
                .thenReturn(new BrokerAccountSummary(
                        "account-12", "TASTYTRADE", null,
                        new BigDecimal("250.00"), new BigDecimal("300.00")));
        BrokerAccountBalanceSnapshotService snapshotService =
                mock(BrokerAccountBalanceSnapshotService.class);
        when(snapshotService.find(101L)).thenReturn(Optional.empty());
        PortfolioSnapshotPersistenceService syncStateService =
                mock(PortfolioSnapshotPersistenceService.class);
        BrokerAccountBalanceSyncService service = new BrokerAccountBalanceSyncService(
                enabledSyncProperties(),
                accountService,
                brokerService,
                snapshotService,
                mock(BrokerAccountMarketStatusSyncService.class),
                syncStateService,
                mock(UserRepository.class),
                mock(SimpUserRegistry.class),
                mock(SimpMessagingTemplate.class),
                Runnable::run);

        assertThatThrownBy(() -> service.getCurrentSummary(
                12L, 101L, "account-12", "TASTYTRADE", "SANDBOX"))
                .isInstanceOf(BrokerApiException.class);

        verify(snapshotService, never()).save(anyLong(), anyString(), any());
        verify(syncStateService).markFailed(
                eq(101L), eq(BrokerSyncType.BALANCES), any(BrokerApiException.class));
    }

    private BrokerSyncProperties enabledSyncProperties() {
        BrokerSyncProperties properties = new BrokerSyncProperties();
        properties.setEnabled(true);
        return properties;
    }

    private BrokerAccountDto boundAccount(String environment) {
        BrokerAccountDto account = new BrokerAccountDto();
        account.setId(101L);
        account.setCurrentBindingUserId(12L);
        account.setAccountNo("account-12");
        account.setBrokerCode("TASTYTRADE");
        account.setApiEnvironment(environment);
        account.setStatus("ACTIVE");
        return account;
    }
}
