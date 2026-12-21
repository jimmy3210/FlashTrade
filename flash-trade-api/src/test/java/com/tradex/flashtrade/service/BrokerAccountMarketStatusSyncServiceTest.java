package com.tradex.flashtrade.service;

import com.tradex.flashtrade.broker.dto.OrderValidityWindow;
import com.tradex.flashtrade.dto.admin.BrokerAccountDto;
import com.tradex.flashtrade.entity.BrokerAccountMarketStatusSnapshot;
import com.tradex.flashtrade.repository.UserRepository;
import java.time.LocalDateTime;
import java.util.Optional;
import java.util.concurrent.Executor;
import org.junit.jupiter.api.Test;
import org.springframework.messaging.simp.SimpMessagingTemplate;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.*;

class BrokerAccountMarketStatusSyncServiceTest {

    @Test
    void firstDisplayReadPersistsTheBrokerWindowBeforeReturningIt() {
        BrokerAccountService accountService = mock(BrokerAccountService.class);
        when(accountService.findActiveBoundTastytradeAccountForSync(12L, "account-12"))
                .thenReturn(Optional.of(boundAccount()));
        BrokerService brokerService = mock(BrokerService.class);
        when(brokerService.getOrderValidityWindow("TASTYTRADE", "account-12"))
                .thenReturn(OrderValidityWindow.PRE_MARKET);
        BrokerAccountMarketStatusSnapshotService snapshotService =
                mock(BrokerAccountMarketStatusSnapshotService.class);
        BrokerAccountMarketStatusSnapshot persisted = snapshot(
                OrderValidityWindow.PRE_MARKET, "SANDBOX", LocalDateTime.now());
        when(snapshotService.find(101L)).thenReturn(Optional.empty());
        when(snapshotService.save(101L, "SANDBOX", OrderValidityWindow.PRE_MARKET))
                .thenReturn(persisted);
        BrokerAccountMarketStatusSyncService service = service(
                accountService, brokerService, snapshotService);

        OrderValidityWindow window = service.getCurrentWindow(
                12L, 101L, "account-12", "TASTYTRADE", "SANDBOX");

        assertThat(window).isEqualTo(OrderValidityWindow.PRE_MARKET);
        verify(snapshotService).save(101L, "SANDBOX", OrderValidityWindow.PRE_MARKET);
    }

    @Test
    void freshSnapshotIsReturnedWithoutCallingTheBroker() {
        BrokerAccountMarketStatusSnapshotService snapshotService =
                mock(BrokerAccountMarketStatusSnapshotService.class);
        when(snapshotService.find(101L)).thenReturn(Optional.of(
                snapshot(OrderValidityWindow.REGULAR, "SANDBOX", LocalDateTime.now())));
        BrokerService brokerService = mock(BrokerService.class);
        BrokerAccountMarketStatusSyncService service = service(
                mock(BrokerAccountService.class), brokerService, snapshotService);

        OrderValidityWindow window = service.getCurrentWindow(
                12L, 101L, "account-12", "TASTYTRADE", "SANDBOX");

        assertThat(window).isEqualTo(OrderValidityWindow.REGULAR);
        verifyNoInteractions(brokerService);
    }

    @Test
    void staleSnapshotIsNotReturnedAsTheCurrentMarketWindow() {
        BrokerAccountMarketStatusSnapshotService snapshotService =
                mock(BrokerAccountMarketStatusSnapshotService.class);
        when(snapshotService.find(101L)).thenReturn(Optional.of(
                snapshot(
                        OrderValidityWindow.REGULAR,
                        "SANDBOX",
                        LocalDateTime.now().minusMinutes(2))));
        Executor executor = mock(Executor.class);
        BrokerAccountMarketStatusSyncService service = new BrokerAccountMarketStatusSyncService(
                mock(BrokerAccountService.class),
                mock(BrokerService.class),
                snapshotService,
                mock(UserRepository.class),
                mock(SimpMessagingTemplate.class),
                executor);

        OrderValidityWindow window = service.getCurrentWindow(
                12L, 101L, "account-12", "TASTYTRADE", "SANDBOX");

        assertThat(window).isEqualTo(OrderValidityWindow.UNAVAILABLE);
        verify(executor).execute(any(Runnable.class));
    }

    @Test
    void initialSyncFailureDoesNotCreateASuccessShapedSnapshot() {
        BrokerAccountService accountService = mock(BrokerAccountService.class);
        when(accountService.findActiveBoundTastytradeAccountForSync(12L, "account-12"))
                .thenReturn(Optional.of(boundAccount()));
        BrokerService brokerService = mock(BrokerService.class);
        when(brokerService.getOrderValidityWindow("TASTYTRADE", "account-12"))
                .thenThrow(new IllegalStateException("broker unavailable"));
        BrokerAccountMarketStatusSnapshotService snapshotService =
                mock(BrokerAccountMarketStatusSnapshotService.class);
        when(snapshotService.find(101L)).thenReturn(Optional.empty());
        BrokerAccountMarketStatusSyncService service = service(
                accountService, brokerService, snapshotService);

        assertThatThrownBy(() -> service.getCurrentWindow(
                12L, 101L, "account-12", "TASTYTRADE", "SANDBOX"))
                .isInstanceOf(IllegalStateException.class);

        verify(snapshotService, never()).save(anyLong(), anyString(), any());
    }

    private BrokerAccountMarketStatusSyncService service(
            BrokerAccountService accountService,
            BrokerService brokerService,
            BrokerAccountMarketStatusSnapshotService snapshotService) {
        return new BrokerAccountMarketStatusSyncService(
                accountService,
                brokerService,
                snapshotService,
                mock(UserRepository.class),
                mock(SimpMessagingTemplate.class),
                mock(Executor.class));
    }

    private BrokerAccountDto boundAccount() {
        BrokerAccountDto account = new BrokerAccountDto();
        account.setId(101L);
        account.setCurrentBindingUserId(12L);
        account.setAccountNo("account-12");
        account.setBrokerCode("TASTYTRADE");
        account.setApiEnvironment("SANDBOX");
        return account;
    }

    private BrokerAccountMarketStatusSnapshot snapshot(
            OrderValidityWindow window, String environment, LocalDateTime snapshotAt) {
        BrokerAccountMarketStatusSnapshot snapshot = new BrokerAccountMarketStatusSnapshot();
        snapshot.setBrokerAccountId(101L);
        snapshot.setMarketWindow(window);
        snapshot.setSourceEnvironment(environment);
        snapshot.setSnapshotAt(snapshotAt);
        return snapshot;
    }
}
