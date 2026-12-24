package com.tradex.flashtrade.broker.tastytrade;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;
import static org.mockito.ArgumentMatchers.anyList;
import static org.mockito.ArgumentMatchers.eq;

import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Method;
import java.math.BigDecimal;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.stream.Collectors;
import java.util.stream.IntStream;

import org.junit.jupiter.api.Test;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.tradex.flashtrade.broker.dto.MarketData;
import com.tradex.flashtrade.config.BrokerMode;
import com.tradex.flashtrade.dto.admin.BrokerAccountDto;
import com.tradex.flashtrade.exception.BrokerApiException;
import com.tradex.flashtrade.exception.BusinessException;
import com.tradex.flashtrade.exception.ErrorCode;
import com.tradex.flashtrade.service.BrokerConfigService;
import com.tradex.flashtrade.service.BrokerAccountService;
import com.tradex.flashtrade.service.MarketDataService;
import com.tradex.flashtrade.service.MarketPushService;
import com.tradex.flashtrade.service.MarketSchedulerService;

import reactor.core.publisher.Sinks;

class TastytradeMarketStreamServiceTest {

    @Test
    void parsesWrappedQuoteAndTradeFeedEvents() throws Exception {
        BrokerConfigService configService = mock(BrokerConfigService.class);
        MarketDataService marketDataService = mock(MarketDataService.class);
        MarketPushService marketPushService = mock(MarketPushService.class);
        TastytradeMarketStreamService service = sandboxService(
                mock(TastytradeRestClient.class), configService, marketDataService, marketPushService);
        service.updateSubscriptions(Set.of("aapl"));

        Method handler = TastytradeMarketStreamService.class.getDeclaredMethod(
                "handleFeedData", JsonNode.class);
        handler.setAccessible(true);
        JsonNode data = new ObjectMapper().readTree("""
                [
                  ["Summary", ["Summary", "AAPL", 189.00]],
                  ["Quote", ["Quote", "AAPL", 190.10, 190.20, 100, 200]],
                  ["Trade", ["Trade", "AAPL", 190.15, 123, 1]]
                ]
                """);
        handler.invoke(service, data);

        var captor = org.mockito.ArgumentCaptor.forClass(MarketData.class);
        verify(marketDataService, times(3)).put(captor.capture());
        MarketData lastUpdate = captor.getAllValues().get(2);
        assertEquals(new BigDecimal("190.15"), lastUpdate.getLastPrice());
        assertEquals(new BigDecimal("189.0"), lastUpdate.getPreviousClose());
        assertEquals(new BigDecimal("190.1"), lastUpdate.getBidPrice());
        assertEquals(new BigDecimal("190.2"), lastUpdate.getAskPrice());
        verify(marketPushService, times(3)).pushMarketData(captor.capture());
    }

    @Test
    void configuresAndSubscribesToSummaryPreviousClose() throws Exception {
        TastytradeMarketStreamService service = sandboxService(
                mock(TastytradeRestClient.class), mock(BrokerConfigService.class),
                mock(MarketDataService.class), mock(MarketPushService.class));

        Method feedSetupMethod = TastytradeMarketStreamService.class.getDeclaredMethod("feedSetup");
        feedSetupMethod.setAccessible(true);
        @SuppressWarnings("unchecked")
        Map<String, Object> setup = (Map<String, Object>) feedSetupMethod.invoke(service);
        @SuppressWarnings("unchecked")
        Map<String, List<String>> fields =
                (Map<String, List<String>>) setup.get("acceptEventFields");
        assertEquals(List.of("eventType", "eventSymbol", "prevDayClosePrice"),
                fields.get("Summary"));

        Method entriesMethod = TastytradeMarketStreamService.class.getDeclaredMethod(
                "subscriptionEntries", Set.class);
        entriesMethod.setAccessible(true);
        @SuppressWarnings("unchecked")
        List<Map<String, String>> entries =
                (List<Map<String, String>>) entriesMethod.invoke(service, Set.of("AAPL"));
        assertEquals(Set.of("Quote", "Trade", "Summary"),
                entries.stream().map(entry -> entry.get("type")).collect(Collectors.toSet()));
    }

    @Test
    void keepsRestSnapshotPreviousCloseForSubsequentStreamEvents() throws Exception {
        TastytradeRestClient restClient = mock(TastytradeRestClient.class);
        MarketSchedulerService marketScheduler = mock(MarketSchedulerService.class);
        MarketDataService marketDataService = mock(MarketDataService.class);
        MarketPushService marketPushService = mock(MarketPushService.class);
        MarketData snapshot = MarketData.builder()
                .symbol("AAPL")
                .lastPrice(new BigDecimal("190.00"))
                .previousClose(new BigDecimal("189.00"))
                .build();
        when(restClient.getBatchMarketData(
                "live-account", List.of("AAPL"), BrokerMode.PRODUCTION))
                .thenReturn(Map.of("AAPL", snapshot));
        TastytradeMarketStreamService service = new TastytradeMarketStreamService(
                restClient, mock(BrokerConfigService.class), null, null,
                marketDataService, marketPushService, marketScheduler, new ObjectMapper(),
                mock(TastytradeDxLinkSessionRegistry.class), true);
        setField(service, "streamMode", BrokerMode.PRODUCTION);
        setField(service, "streamAccountNumber", "live-account");
        @SuppressWarnings("unchecked")
        Set<String> desiredSymbols = getField(service, "desiredSymbols");
        desiredSymbols.add("AAPL");

        Method snapshotPublisher = TastytradeMarketStreamService.class
                .getDeclaredMethod("publishRestSnapshotIfSupported");
        snapshotPublisher.setAccessible(true);
        snapshotPublisher.invoke(service);

        Method handler = TastytradeMarketStreamService.class.getDeclaredMethod(
                "handleFeedData", JsonNode.class);
        handler.setAccessible(true);
        handler.invoke(service, new ObjectMapper().readTree("""
                [["Trade", ["Trade", "AAPL", 191.00, 123, 1]]]
                """));

        var captor = org.mockito.ArgumentCaptor.forClass(MarketData.class);
        verify(marketScheduler, times(2)).publishTastytradeStreamQuote(captor.capture());
        assertEquals(new BigDecimal("189.00"), captor.getAllValues().get(0).getPreviousClose());
        assertEquals(new BigDecimal("189.00"), captor.getAllValues().get(1).getPreviousClose());
        assertEquals(0, new BigDecimal("191.00")
                .compareTo(captor.getAllValues().get(1).getLastPrice()));
    }

    @Test
    void tradeEventsDoNotRefreshTheQuoteTimestamp() throws Exception {
        MarketDataService marketDataService = mock(MarketDataService.class);
        TastytradeMarketStreamService service = sandboxService(
                mock(TastytradeRestClient.class), mock(BrokerConfigService.class),
                marketDataService, mock(MarketPushService.class));
        service.updateSubscriptions(Set.of("AAPL"));
        Method handler = TastytradeMarketStreamService.class.getDeclaredMethod(
                "handleFeedData", JsonNode.class);
        handler.setAccessible(true);
        ObjectMapper objectMapper = new ObjectMapper();

        handler.invoke(service, objectMapper.readTree("""
                [["Quote", ["Quote", "AAPL", 190.10, 190.20, 100, 200]]]
                """));
        @SuppressWarnings("unchecked")
        Map<String, MarketData> latestData = getField(service, "latestData");
        latestData.get("AAPL").setTimestamp(1234L);

        handler.invoke(service, objectMapper.readTree("""
                [["Trade", ["Trade", "AAPL", 190.15, 123, 1]]]
                """));

        var captor = org.mockito.ArgumentCaptor.forClass(MarketData.class);
        verify(marketDataService, times(2)).put(captor.capture());
        assertEquals(1234L, captor.getAllValues().get(1).getTimestamp());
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
        verifyNoInteractions(restClient);
    }

    @Test
    void excludesMockAccountsAndKeepsOnlySandboxSubscriptions() throws Exception {
        BrokerAccountDto mockAccount = new BrokerAccountDto();
        mockAccount.setAccountNo("mock-account");
        BrokerAccountDto sandboxAccount = new BrokerAccountDto();
        sandboxAccount.setAccountNo("sandbox-account");
        BrokerAccountService accountService = mock(BrokerAccountService.class);
        when(accountService.getActiveBoundTastytradeAccountsForSync())
                .thenReturn(java.util.List.of(mockAccount, sandboxAccount));
        when(accountService.getTastytradeModeForAccount("mock-account")).thenReturn(BrokerMode.MOCK);
        when(accountService.getTastytradeModeForAccount("sandbox-account")).thenReturn(BrokerMode.SANDBOX);
        TastytradeTokenService tokenService = mock(TastytradeTokenService.class);
        when(tokenService.credentialsMatch(
                java.util.List.of("sandbox-account"), BrokerMode.SANDBOX)).thenReturn(true);
        MarketSchedulerService marketScheduler = mock(MarketSchedulerService.class);
        when(marketScheduler.getSubscribedSymbolsForBroker("TASTYTRADE", "SANDBOX"))
                .thenReturn(Set.of("AAPL"));
        TastytradeMarketStreamService service = new TastytradeMarketStreamService(
                mock(TastytradeRestClient.class),
                mock(BrokerConfigService.class),
                accountService,
                tokenService,
                mock(MarketDataService.class),
                mock(MarketPushService.class),
                marketScheduler,
                new ObjectMapper(),
                mock(TastytradeDxLinkSessionRegistry.class),
                true);

        service.updateSubscriptions(Set.of("AAPL", "MSFT"));

        assertTrue(service.isEnabled());
        assertEquals(Set.of("AAPL"), getField(service, "desiredSymbols"));
        verify(tokenService, times(3)).credentialsMatch(
                java.util.List.of("sandbox-account"), BrokerMode.SANDBOX);
    }

    @Test
    void maintainsSeparateSubscriptionsForLiveAndSandboxAccounts() throws Exception {
        BrokerAccountDto liveAccount = new BrokerAccountDto();
        liveAccount.setAccountNo("live-account");
        BrokerAccountDto sandboxAccount = new BrokerAccountDto();
        sandboxAccount.setAccountNo("sandbox-account");
        BrokerAccountService accountService = mock(BrokerAccountService.class);
        when(accountService.getActiveBoundTastytradeAccountsForSync())
                .thenReturn(List.of(liveAccount, sandboxAccount));
        when(accountService.getTastytradeModeForAccount("live-account"))
                .thenReturn(BrokerMode.PRODUCTION);
        when(accountService.getTastytradeModeForAccount("sandbox-account"))
                .thenReturn(BrokerMode.SANDBOX);
        TastytradeTokenService tokenService = mock(TastytradeTokenService.class);
        when(tokenService.credentialsMatch(List.of("live-account"), BrokerMode.PRODUCTION))
                .thenReturn(true);
        when(tokenService.credentialsMatch(List.of("sandbox-account"), BrokerMode.SANDBOX))
                .thenReturn(true);
        MarketSchedulerService marketScheduler = mock(MarketSchedulerService.class);
        when(marketScheduler.getSubscribedSymbolsForBroker("TASTYTRADE", "LIVE"))
                .thenReturn(Set.of("MSFT"));
        when(marketScheduler.getSubscribedSymbolsForBroker("TASTYTRADE", "SANDBOX"))
                .thenReturn(Set.of("AAPL"));
        TastytradeMarketStreamService service = new TastytradeMarketStreamService(
                mock(TastytradeRestClient.class),
                mock(BrokerConfigService.class),
                accountService,
                tokenService,
                mock(MarketDataService.class),
                mock(MarketPushService.class),
                marketScheduler,
                new ObjectMapper(),
                mock(TastytradeDxLinkSessionRegistry.class),
                true);

        service.updateSubscriptions(Set.of("AAPL", "MSFT"));

        @SuppressWarnings("unchecked")
        Map<BrokerMode, TastytradeMarketStreamService> streams =
                getField(service, "environmentStreams");
        assertTrue(service.isEnabled());
        TastytradeMarketStreamService liveStream = streams.get(BrokerMode.PRODUCTION);
        TastytradeMarketStreamService sandboxStream = streams.get(BrokerMode.SANDBOX);
        assertEquals(Set.of("MSFT"), getField(liveStream, "desiredSymbols"));
        assertEquals(Set.of("AAPL"), getField(sandboxStream, "desiredSymbols"));
        assertEquals("live-account", getField(liveStream, "streamAccountNumber"));
        assertEquals(BrokerMode.PRODUCTION, getField(liveStream, "streamMode"));
        assertEquals("sandbox-account", getField(sandboxStream, "streamAccountNumber"));
        assertEquals(BrokerMode.SANDBOX, getField(sandboxStream, "streamMode"));
        setField(liveStream, "feedReady", true);
        setField(liveStream, "outbound", Sinks.many().replay().limit(64));
        assertTrue(service.isStreaming("LIVE"));
        assertFalse(service.isStreaming("SANDBOX"));
    }

    @Test
    void rejectsSubscriptionSetThatWouldExceedLocalChangeRateBudget() {
        BrokerConfigService configService = mock(BrokerConfigService.class);
        TastytradeMarketStreamService service = sandboxService(
                mock(TastytradeRestClient.class), configService,
                mock(MarketDataService.class), mock(MarketPushService.class));
        Set<String> symbols = IntStream.range(0, 3_334)
                .mapToObj(index -> "S" + index)
                .collect(Collectors.toSet());

        BusinessException exception = assertThrows(BusinessException.class,
                () -> service.updateSubscriptions(symbols));

        assertEquals(ErrorCode.TOO_MANY_REQUESTS, exception.getErrorCode());
    }

    @Test
    void rejectsSubscriptionChangesOverWindowWithoutChangingDesiredSet() throws Exception {
        BrokerConfigService configService = mock(BrokerConfigService.class);
        TastytradeMarketStreamService service = sandboxService(
                mock(TastytradeRestClient.class), configService,
                mock(MarketDataService.class), mock(MarketPushService.class));
        Set<String> firstSymbols = IntStream.range(0, 3_333)
                .mapToObj(index -> "A" + index)
                .collect(Collectors.toSet());
        Set<String> replacementSymbols = IntStream.range(0, 3_333)
                .mapToObj(index -> "B" + index)
                .collect(Collectors.toSet());

        service.updateSubscriptions(firstSymbols);
        @SuppressWarnings("unchecked")
        Map<BrokerMode, TastytradeMarketStreamService> streams =
                getField(service, "environmentStreams");
        TastytradeMarketStreamService sandboxStream = streams.get(BrokerMode.SANDBOX);
        setField(sandboxStream, "feedReady", true);
        setField(sandboxStream, "outbound", Sinks.many().replay().limit(64));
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

    private TastytradeMarketStreamService sandboxService(
            TastytradeRestClient restClient,
            BrokerConfigService configService,
            MarketDataService marketDataService,
            MarketPushService marketPushService) {
        BrokerAccountDto account = new BrokerAccountDto();
        account.setAccountNo("sandbox-account");
        BrokerAccountService accountService = mock(BrokerAccountService.class);
        when(accountService.getActiveBoundTastytradeAccountsForSync()).thenReturn(java.util.List.of(account));
        when(accountService.getTastytradeModeForAccount("sandbox-account")).thenReturn(BrokerMode.SANDBOX);
        TastytradeTokenService tokenService = mock(TastytradeTokenService.class);
        when(tokenService.credentialsMatch(anyList(), eq(BrokerMode.SANDBOX))).thenReturn(true);
        return new TastytradeMarketStreamService(
                restClient, configService, accountService, tokenService,
                marketDataService, marketPushService, new ObjectMapper(),
                mock(TastytradeDxLinkSessionRegistry.class), true);
    }

    @SuppressWarnings("unchecked")
    private static <T> T getField(Object target, String name) throws Exception {
        var field = target.getClass().getDeclaredField(name);
        field.setAccessible(true);
        return (T) field.get(target);
    }
}
