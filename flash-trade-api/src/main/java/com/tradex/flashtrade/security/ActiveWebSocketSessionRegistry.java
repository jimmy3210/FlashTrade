package com.tradex.flashtrade.security;

import java.io.IOException;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ConcurrentMap;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;
import org.springframework.web.socket.CloseStatus;
import org.springframework.web.socket.WebSocketHandler;
import org.springframework.web.socket.WebSocketSession;
import org.springframework.web.socket.handler.WebSocketHandlerDecorator;
import org.springframework.web.socket.handler.WebSocketHandlerDecoratorFactory;

@Component
public class ActiveWebSocketSessionRegistry implements WebSocketHandlerDecoratorFactory {

    private static final Logger log = LoggerFactory.getLogger(ActiveWebSocketSessionRegistry.class);

    private final ConcurrentMap<String, WebSocketSession> sessions = new ConcurrentHashMap<>();
    private final ConcurrentMap<String, String> sessionUsernames = new ConcurrentHashMap<>();

    @Override
    public WebSocketHandler decorate(WebSocketHandler handler) {
        return new WebSocketHandlerDecorator(handler) {
            @Override
            public void afterConnectionEstablished(WebSocketSession session) throws Exception {
                super.afterConnectionEstablished(session);
                sessions.put(session.getId(), session);
            }

            @Override
            public void afterConnectionClosed(WebSocketSession session, CloseStatus closeStatus)
                    throws Exception {
                sessionUsernames.remove(session.getId());
                sessions.remove(session.getId());
                super.afterConnectionClosed(session, closeStatus);
            }
        };
    }

    public void registerUsername(String sessionId, String username) {
        if (sessionId != null && username != null && sessions.containsKey(sessionId)) {
            sessionUsernames.put(sessionId, username);
        }
    }

    public void disconnectUserSessions(String username) {
        sessionUsernames.forEach((sessionId, sessionUsername) -> {
            if (!username.equals(sessionUsername)
                    || !sessionUsernames.remove(sessionId, sessionUsername)) {
                return;
            }
            disconnectSession(sessionId);
        });
    }

    public void disconnectSession(String sessionId) {
        if (sessionId == null) {
            return;
        }
        sessionUsernames.remove(sessionId);
        WebSocketSession session = sessions.get(sessionId);
        if (session == null || !session.isOpen()) {
            return;
        }
        try {
            session.close(CloseStatus.POLICY_VIOLATION);
        } catch (IOException exception) {
            log.warn("Failed to close WebSocket session after authentication change");
        }
    }
}
