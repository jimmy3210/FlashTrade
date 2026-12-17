package com.tradex.flashtrade.config;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.tradex.flashtrade.security.StompAuthenticationInterceptor;
import com.tradex.flashtrade.security.ActiveWebSocketSessionRegistry;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Configuration;
import org.springframework.messaging.converter.MappingJackson2MessageConverter;
import org.springframework.messaging.converter.MessageConverter;
import org.springframework.messaging.simp.config.ChannelRegistration;
import org.springframework.messaging.simp.config.MessageBrokerRegistry;
import org.springframework.web.socket.config.annotation.EnableWebSocketMessageBroker;
import org.springframework.web.socket.config.annotation.StompEndpointRegistry;
import org.springframework.web.socket.config.annotation.WebSocketTransportRegistration;
import org.springframework.web.socket.config.annotation.WebSocketMessageBrokerConfigurer;

import java.util.List;

@Configuration
@EnableWebSocketMessageBroker
public class WebSocketConfig implements WebSocketMessageBrokerConfigurer {

    @Value("${app.cors.allowed-origins:http://localhost:3000,http://localhost:5173}")
    private String[] allowedOrigins;

    private final StompAuthenticationInterceptor stompAuthenticationInterceptor;
    private final ActiveWebSocketSessionRegistry sessionRegistry;
    private final ObjectMapper apiObjectMapper;

    public WebSocketConfig(
            StompAuthenticationInterceptor stompAuthenticationInterceptor,
            ActiveWebSocketSessionRegistry sessionRegistry,
            @Qualifier("apiObjectMapper") ObjectMapper apiObjectMapper) {
        this.stompAuthenticationInterceptor = stompAuthenticationInterceptor;
        this.sessionRegistry = sessionRegistry;
        this.apiObjectMapper = apiObjectMapper;
    }

    @Override
    public void registerStompEndpoints(StompEndpointRegistry registry) {
        registry.addEndpoint("/ws/native")
                .setAllowedOrigins(allowedOrigins);
        registry.addEndpoint("/ws")
                .setAllowedOrigins(allowedOrigins)
                .withSockJS();
    }

    @Override
    public void configureMessageBroker(MessageBrokerRegistry registry) {
        registry.setApplicationDestinationPrefixes("/app");
        registry.setUserDestinationPrefix("/user");
        registry.enableSimpleBroker("/topic", "/queue");
    }

    @Override
    public boolean configureMessageConverters(List<MessageConverter> messageConverters) {
        MappingJackson2MessageConverter converter = new MappingJackson2MessageConverter();
        converter.setObjectMapper(apiObjectMapper);
        messageConverters.add(converter);
        return false;
    }

    @Override
    public void configureClientInboundChannel(ChannelRegistration registration) {
        registration.interceptors(stompAuthenticationInterceptor);
    }

    @Override
    public void configureWebSocketTransport(WebSocketTransportRegistration registration) {
        registration.addDecoratorFactory(sessionRegistry);
    }
}
