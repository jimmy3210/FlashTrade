package com.tradex.flashtrade.service;

import com.tradex.flashtrade.security.ActiveWebSocketSessionRegistry;
import org.springframework.stereotype.Component;
import org.springframework.transaction.event.TransactionalEventListener;

@Component
public class TraderPasswordChangedListener {

    private final ActiveWebSocketSessionRegistry sessionRegistry;

    public TraderPasswordChangedListener(ActiveWebSocketSessionRegistry sessionRegistry) {
        this.sessionRegistry = sessionRegistry;
    }

    @TransactionalEventListener
    public void disconnectSessionsAfterPasswordChange(TraderPasswordChangedEvent event) {
        sessionRegistry.disconnectUserSessions(event.username());
    }
}
