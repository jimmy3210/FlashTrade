package com.tradex.flashtrade.controller;

import com.tradex.flashtrade.dto.admin.BrokerAccountDto;
import com.tradex.flashtrade.security.ActiveWebSocketSessionRegistry;
import com.tradex.flashtrade.service.BrokerAccountService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import static org.mockito.Mockito.*;

class BrokerAccountAdminControllerTest {

    private BrokerAccountService brokerAccountService;
    private ActiveWebSocketSessionRegistry sessionRegistry;
    private BrokerAccountAdminController controller;

    @BeforeEach
    void setUp() {
        brokerAccountService = mock(BrokerAccountService.class);
        sessionRegistry = mock(ActiveWebSocketSessionRegistry.class);
        controller = new BrokerAccountAdminController(brokerAccountService, sessionRegistry);
    }

    @Test
    void changingCurrentAccountDisconnectsTheUserWebSocket() {
        BrokerAccountDto account = boundAccount(7L, "trader");
        when(brokerAccountService.setCurrentAccountForUser(7L, 42L)).thenReturn(account);

        controller.setCurrentAccountForUser(7L, 42L);

        verify(sessionRegistry).disconnectUserSessions("trader");
    }

    @Test
    void unbindingCurrentAccountDisconnectsTheUserWebSocket() {
        BrokerAccountDto account = boundAccount(7L, "trader");
        when(brokerAccountService.getAccount(42L)).thenReturn(account);

        controller.unbindCurrentAccountForUser(7L, 42L);

        verify(brokerAccountService).unbindCurrentAccountForUser(7L, 42L);
        verify(sessionRegistry).disconnectUserSessions("trader");
    }

    private BrokerAccountDto boundAccount(Long userId, String username) {
        BrokerAccountDto account = new BrokerAccountDto();
        account.setId(42L);
        account.setCurrentBindingUserId(userId);
        account.setCurrentBindingUsername(username);
        account.setAccountNo("account-42");
        return account;
    }
}
