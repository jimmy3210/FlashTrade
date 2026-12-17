package com.tradex.flashtrade.security;

import org.junit.jupiter.api.Test;
import org.springframework.web.socket.CloseStatus;
import org.springframework.web.socket.WebSocketHandler;
import org.springframework.web.socket.WebSocketSession;

import static org.mockito.Mockito.*;

class ActiveWebSocketSessionRegistryTest {

    @Test
    void disconnectUserSessionsClosesOnlyTheMatchingUsersConnections() throws Exception {
        ActiveWebSocketSessionRegistry registry = new ActiveWebSocketSessionRegistry();
        WebSocketHandler delegate = mock(WebSocketHandler.class);
        WebSocketHandler decorated = registry.decorate(delegate);
        WebSocketSession traderSession = mock(WebSocketSession.class);
        WebSocketSession otherSession = mock(WebSocketSession.class);
        when(traderSession.getId()).thenReturn("trader-session");
        when(traderSession.isOpen()).thenReturn(true);
        when(otherSession.getId()).thenReturn("other-session");
        when(otherSession.isOpen()).thenReturn(true);

        decorated.afterConnectionEstablished(traderSession);
        decorated.afterConnectionEstablished(otherSession);
        registry.registerUsername("trader-session", "trader01");
        registry.registerUsername("other-session", "trader02");

        registry.disconnectUserSessions("trader01");

        verify(traderSession).close(CloseStatus.POLICY_VIOLATION);
        verify(otherSession, never()).close(any());
    }
}
