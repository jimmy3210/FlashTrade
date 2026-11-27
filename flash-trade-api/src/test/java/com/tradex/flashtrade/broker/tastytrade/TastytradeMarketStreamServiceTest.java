package com.tradex.flashtrade.broker.tastytrade;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Method;
import java.math.BigDecimal;
import java.util.Set;
import java.util.stream.Collectors;
import java.util.stream.IntStream;

import org.junit.jupiter.api.Test;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.tradex.flashtrade.broker.dto.MarketData;
import com.tradex.flashtrade.config.BrokerMode;
import com.tradex.flashtrade.exception.BrokerApiException;
import com.tradex.flashtrade.exception.BusinessException;
import com.tradex.flashtrade.exception.ErrorCode;
import com.tradex.flashtrade.service.BrokerConfigService;
import com.tradex.flashtrade.service.MarketDataService;
import com.tradex.flashtrade.service.MarketPushService;

import reactor.core.publisher.Sinks;

class TastytradeMarketStreamServiceTest {

    @Test
    void parsesWrappedQuoteAndTradeFeedEvents() throws Exception {
        BrokerConfigService configService = mock(BrokerConfigService.class);
        when(configService.getEffectiveMode("TASTYTRADE")).thenReturn(BrokerMode.SANDBOX);
        MarketDataService marketDataService = mock(MarketDataService.class);
        MarketPushService marketPushService = mock(MarketPushService.class);
        TastytradeMarketStreamService service = new TastytradeMarketStreamService(
                mock(TastytradeRestClient.class), configService, marketDataService,
                marketPushService, new ObjectMapper(), mock(TastytradeDxLinkSessionRegistry.class), true);
        service.updateSubscriptions(Set.of("aapl"));

        Method handler = TastytradeMarketStreamService.class.getDeclaredMethod(
                "handleFeedData", JsonNode.class);
        handler.setAccessible(true);
        JsonNode data = new ObjectMapper().readTree("""
                [
                  ["Quote", ["Quote", "AAPL", 190.10, 190.20, 100, 200]],
                  ["Trade", ["Trade", "AAPL", 190.15, 123, 1]]
                ]
                """);
        handler.invoke(service, data);

        var captor = org.mockito.ArgumentCaptor.forClass(MarketData.class);
        verify(marketDataService, times(2)).put(captor.capture());
        MarketData lastUpdate = captor.getAllValues().get(1);
        assertEquals(new BigDecimal("190.15"), lastUpdate.getLastPrice());
        assertEquals(new BigDecimal("190.1"), lastUpdate.getBidPrice());
        assertEquals(new BigDecimal("190.2"), lastUpdate.getAskPrice());
        verify(marketPushService, times(2)).pushMarketData(captor.capture());
    }

    @Test
    void rejectsNonDxfeedWebsocketEndpoint() throws Exception {
        TastytradeMarketStreamService service = new TastytradeMarketStreamService(
                mock(TastytradeRestClient.class), mock(BrokerConfigService.class),
                mock(MarketDataService.class), mock(MarketPushService.class),
                new ObjectMapper(), mock(TastytradeDxLinkSessionRegistry.class), false);
        Method validator = TastytradeMarketStreamService.class.getDeclaredMethod(
                "validatedDxLinkUri", String.class);
        validator.setAccessible(true);

        InvocationTargetException exception = assertThrows(InvocationTargetException.class,
                () -> validator.invoke(service, "wss://attacker.example/dxlink"));
        assertEquals(BrokerApiException.class, exception.getCause().getClass());
    }

    @Test
    void mockModeNeverRequestsAQuoteToken() {
        BrokerConfigService configService = mock(BrokerConfigService.class);
        when(configService.getEffectiveMode("TASTYTRADE")).thenReturn(BrokerMode.MOCK);
        TastytradeRestClient restClient = mock(TastytradeRestClient.class);
        TastytradeMarketStreamService service = new TastytradeMarketStreamService(
                restClient, configService, mock(MarketDataService.class),
                mock(MarketPushService.class), new ObjectMapper(),
                mock(TastytradeDxLinkSessionRegistry.class), true);

        service.updateSubscriptions(Set.of("AAPL"));

        assertFalse(service.isEnabled());
        verify(restClient, never()).getQuoteToken();
    }

    @Test
    void rejectsSubscriptionSetThatWouldExceedLocalChangeRateBudget() {
        BrokerConfigService configService = mock(BrokerConfigService.class);
        when(configService.getEffectiveMode("TASTYTRADE")).thenReturn(BrokerMode.SANDBOX);
        TastytradeMarketStreamService service = new TastytradeMarketStreamService(
                mock(TastytradeRestClient.class), configService,
                mock(MarketDataService.class), mock(MarketPushService.class),
                new ObjectMapper(), mock(TastytradeDxLinkSessionRegistry.class), true);
        Set<String> symbols = IntStream.range(0, 5_001)
                .mapToObj(index -> "S" + index)
                .collect(Collectors.toSet());

        BusinessException exception = assertThrows(BusinessException.class,
                () -> service.updateSubscriptions(symbols));

        assertEquals(ErrorCode.TOO_MANY_REQUESTS, exception.getErrorCode());
    }

    @Test
    void rejectsSubscriptionChangesOverWindowWithoutChangingDesiredSet() throws Exception {
        BrokerConfigService configService = mock(BrokerConfigService.class);
        when(configService.getEffectiveMode("TASTYTRADE")).thenReturn(BrokerMode.SANDBOX);
        TastytradeMarketStreamService service = new TastytradeMarketStreamService(
                mock(TastytradeRestClient.class), configService,
                mock(MarketDataService.class), mock(MarketPushService.class),
                new ObjectMapper(), mock(TastytradeDxLinkSessionRegistry.class), true);
        Set<String> firstSymbols = IntStream.range(0, 5_000)
                .mapToObj(index -> "A" + index)
                .collect(Collectors.toSet());
        Set<String> replacementSymbols = IntStream.range(0, 5_000)
                .mapToObj(index -> "B" + index)
                .collect(Collectors.toSet());

        service.updateSubscriptions(firstSymbols);
        setField(service, "feedReady", true);
        setField(service, "outbound", Sinks.many().replay().limit(64));
        service.updateSubscriptions(firstSymbols);

        BusinessException exception = assertThrows(BusinessException.class,
                () -> service.updateSubscriptions(replacementSymbols));

        assertEquals(ErrorCode.TOO_MANY_REQUESTS, exception.getErrorCode());
        assertEquals(firstSymbols, getField(service, "desiredSymbols"));
    }

    private static void setField(Object target, String name, Object value) throws Exception {
        var field = target.getClass().getDeclaredField(name);
        field.setAccessible(true);
        field.set(target, value);
    }

    @SuppressWarnings("unchecked")
    private static <T> T getField(Object target, String name) throws Exception {
        var field = target.getClass().getDeclaredField(name);
        field.setAccessible(true);
        return (T) field.get(target);
    }
}
