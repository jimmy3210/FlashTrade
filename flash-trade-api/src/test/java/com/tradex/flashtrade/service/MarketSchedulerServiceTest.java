package com.tradex.flashtrade.service;

import ch.qos.logback.classic.Level;
import ch.qos.logback.classic.Logger;
import ch.qos.logback.classic.spi.ILoggingEvent;
import ch.qos.logback.core.read.ListAppender;
import com.tradex.flashtrade.broker.BrokerClient;
import com.tradex.flashtrade.broker.dto.MarketData;
import com.tradex.flashtrade.broker.tastytrade.TastytradeMarketStreamService;
import com.tradex.flashtrade.dto.admin.BrokerAccountDto;
import com.tradex.flashtrade.exception.BrokerApiException;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.jdbc.core.JdbcTemplate;

import java.math.BigDecimal;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.Mockito.*;

@ExtendWith(MockitoExtension.class)
class MarketSchedulerServiceTest {

    @Mock private BrokerClient tastytradeClient;
    @Mock private BrokerClient schwabClient;
    @Mock private MarketDataService marketDataService;
    @Mock private MarketPushService marketPushService;
    @Mock private ObjectProvider<MarketPushService> marketPushProvider;
    @Mock private ObjectProvider<TastytradeMarketStreamService> tastytradeMarketStreamProvider;
    @Mock private TastytradeMarketStreamService tastytradeMarketStream;
    @Mock private JdbcTemplate jdbc;

    private MarketSchedulerService scheduler;

    @BeforeEach
    void setUp() {
        when(tastytradeClient.getBrokerName()).thenReturn("TASTYTRADE");
        when(schwabClient.getBrokerName()).thenReturn("SCHWAB");
        scheduler = new MarketSchedulerService(
                List.of(tastytradeClient, schwabClient),
                marketDataService,
                marketPushProvider,
                tastytradeMarketStreamProvider,
                jdbc);
    }

    @Test
    void fetchesAndPushesQuotesUsingEachUsersSelectedAccount() {
        BrokerAccountDto sandboxAccount = account(42L, "TASTYTRADE", "sandbox-001");
        BrokerAccountDto mockAccount = account(43L, "SCHWAB", "mock-001");
        MarketData sandboxQuote = quote("AAPL", "201.25");
        MarketData mockQuote = quote("AAPL", "202.50");
        when(tastytradeClient.getBatchMarketData("sandbox-001", List.of("AAPL")))
                .thenReturn(Map.of("AAPL", sandboxQuote));
        when(schwabClient.getBatchMarketData("mock-001", List.of("AAPL")))
                .thenReturn(Map.of("AAPL", mockQuote));
        when(marketPushProvider.getObject()).thenReturn(marketPushService);

        scheduler.assignSymbol(7L, "trader-one", sandboxAccount, "AAPL");
        scheduler.setHighPriority(7L, 42L, "AAPL");
        scheduler.assignSymbol(8L, "trader-two", mockAccount, "AAPL");
        scheduler.setHighPriority(8L, 43L, "AAPL");

        scheduler.fetchMarketData();

        verify(tastytradeClient).getBatchMarketData("sandbox-001", List.of("AAPL"));
        verify(schwabClient).getBatchMarketData("mock-001", List.of("AAPL"));
        verify(marketDataService).put(7L, 42L, sandboxQuote);
        verify(marketDataService).put(8L, 43L, mockQuote);
        verify(marketPushService).pushMarketData("trader-one", sandboxQuote);
        verify(marketPushService).pushMarketData("trader-two", mockQuote);
    }

    @Test
    void doesNotInventQuotesWhenSelectedBrokerHasNoMarketDataImplementation() {
        BrokerAccountDto sandboxAccount = account(42L, "TASTYTRADE", "sandbox-001");
        when(tastytradeClient.getBatchMarketData("sandbox-001", List.of("AAPL")))
                .thenThrow(new UnsupportedOperationException());

        scheduler.assignSymbol(7L, "trader-one", sandboxAccount, "AAPL");
        scheduler.setHighPriority(7L, 42L, "AAPL");
        scheduler.fetchMarketData();

        verify(marketDataService, never()).put(anyLong(), anyLong(), any(MarketData.class));
        verify(marketPushService, never()).pushMarketData(anyString(), any(MarketData.class));
    }

    @Test
    void backsOffAfterBrokerApiFailureInsteadOfRepeatingRequestsEveryTick() {
        BrokerAccountDto sandboxAccount = account(42L, "TASTYTRADE", "sandbox-001");
        when(tastytradeClient.getBatchMarketData("sandbox-001", List.of("AAPL")))
                .thenThrow(new BrokerApiException("TASTYTRADE", 401, "token unavailable"));

        scheduler.assignSymbol(7L, "trader-one", sandboxAccount, "AAPL");
        scheduler.setHighPriority(7L, 42L, "AAPL");
        scheduler.fetchMarketData();
        scheduler.fetchMarketData();

        verify(tastytradeClient, times(1))
                .getBatchMarketData("sandbox-001", List.of("AAPL"));
    }

    @Test
    void pollsLiveTastytradeQuotesWhenSharedStreamIsUnavailableAndThrottlesRestFallback() {
        BrokerAccountDto liveAccount = account(42L, "TASTYTRADE", "live-001");
        liveAccount.setApiEnvironment("LIVE");
        MarketData liveQuote = quote("AAPL", "205.25");
        when(tastytradeClient.getBatchMarketData("live-001", List.of("AAPL")))
                .thenReturn(Map.of("AAPL", liveQuote));
        when(marketPushProvider.getObject()).thenReturn(marketPushService);

        scheduler.assignSymbol(7L, "trader-one", liveAccount, "AAPL");
        scheduler.setHighPriority(7L, 42L, "AAPL");
        scheduler.fetchMarketData();
        scheduler.fetchMarketData();

        verify(tastytradeClient, times(1)).getBatchMarketData("live-001", List.of("AAPL"));
        verify(marketDataService).put(7L, 42L, liveQuote);
        verify(marketPushService).pushMarketData("trader-one", liveQuote);
    }

    @Test
    void avoidsRestPollingWhileTastytradeStreamIsActive() {
        BrokerAccountDto liveAccount = account(42L, "TASTYTRADE", "live-001");
        liveAccount.setApiEnvironment("LIVE");
        when(tastytradeMarketStreamProvider.getIfAvailable()).thenReturn(tastytradeMarketStream);
        when(tastytradeMarketStream.isStreaming("LIVE")).thenReturn(true);

        scheduler.assignSymbol(7L, "trader-one", liveAccount, "AAPL");
        scheduler.setHighPriority(7L, 42L, "AAPL");
        scheduler.fetchMarketData();

        verify(tastytradeClient, never()).getBatchMarketData(anyString(), anyList());
        verifyNoInteractions(marketDataService, marketPushService);
    }

    @Test
    void onlySkipsRestForTheEnvironmentWithAnActiveStream() {
        BrokerAccountDto sandboxAccount = account(42L, "TASTYTRADE", "sandbox-001");
        sandboxAccount.setApiEnvironment("SANDBOX");
        BrokerAccountDto liveAccount = account(43L, "TASTYTRADE", "live-001");
        liveAccount.setApiEnvironment("LIVE");
        MarketData liveQuote = quote("AAPL", "205.25");
        when(tastytradeMarketStreamProvider.getIfAvailable()).thenReturn(tastytradeMarketStream);
        when(tastytradeMarketStream.isStreaming("SANDBOX")).thenReturn(true);
        when(tastytradeMarketStream.isStreaming("LIVE")).thenReturn(false);
        when(tastytradeClient.getBatchMarketData("live-001", List.of("AAPL")))
                .thenReturn(Map.of("AAPL", liveQuote));
        when(marketPushProvider.getObject()).thenReturn(marketPushService);

        scheduler.assignSymbol(7L, "sandbox-user", sandboxAccount, "AAPL");
        scheduler.setHighPriority(7L, 42L, "AAPL");
        scheduler.assignSymbol(8L, "live-user", liveAccount, "AAPL");
        scheduler.setHighPriority(8L, 43L, "AAPL");
        scheduler.fetchMarketData();

        verify(tastytradeClient).getBatchMarketData("live-001", List.of("AAPL"));
        verify(tastytradeClient, never()).getBatchMarketData("sandbox-001", List.of("AAPL"));
        verify(marketDataService).put(8L, 43L, liveQuote);
        verify(marketDataService, never()).put(eq(7L), eq(42L), any(MarketData.class));
    }

    @Test
    void doesNotUseLiveRestEndpointAsFallbackForSandbox() {
        BrokerAccountDto sandboxAccount = account(42L, "TASTYTRADE", "sandbox-001");
        sandboxAccount.setApiEnvironment("SANDBOX");
        when(tastytradeMarketStreamProvider.getIfAvailable()).thenReturn(tastytradeMarketStream);
        when(tastytradeMarketStream.isStreaming("SANDBOX")).thenReturn(false);

        scheduler.assignSymbol(7L, "trader-one", sandboxAccount, "AAPL");
        scheduler.setHighPriority(7L, 42L, "AAPL");
        scheduler.fetchMarketData();

        verify(tastytradeClient, never()).getBatchMarketData(anyString(), anyList());
        verifyNoInteractions(marketDataService, marketPushService);
    }

    @Test
    void publishesDxLinkQuoteOnlyToUsersSubscribedThroughTheirTastytradeAccount() {
        BrokerAccountDto sandboxAccount = account(42L, "TASTYTRADE", "sandbox-001");
        sandboxAccount.setApiEnvironment("SANDBOX");
        BrokerAccountDto mockTastytradeAccount = account(43L, "TASTYTRADE", "mock-001");
        MarketData quote = MarketData.builder()
                .symbol("AAPL")
                .bidPrice(new BigDecimal("201.00"))
                .askPrice(new BigDecimal("201.02"))
                .timestamp(System.currentTimeMillis())
                .source("TASTYTRADE_DXLINK")
                .environment("SANDBOX")
                .build();
        when(marketPushProvider.getObject()).thenReturn(marketPushService);
        scheduler.assignSymbol(7L, "trader-one", sandboxAccount, "AAPL");
        scheduler.assignSymbol(8L, "trader-two", account(44L, "SCHWAB", "mock-002"), "MSFT");
        scheduler.assignSymbol(9L, "trader-three", mockTastytradeAccount, "AAPL");

        assertEquals(java.util.Set.of("AAPL"),
                scheduler.getSubscribedSymbolsForBroker("TASTYTRADE", "SANDBOX"));
        scheduler.publishTastytradeStreamQuote(quote);

        verify(marketDataService).put(7L, 42L, quote);
        verify(marketPushService).pushMarketData("trader-one", quote);
        verifyNoMoreInteractions(marketDataService, marketPushService);
    }

    @Test
    void doesNotPublishSandboxQuoteToLiveTastytradeAccount() {
        BrokerAccountDto liveAccount = account(42L, "TASTYTRADE", "live-001");
        liveAccount.setApiEnvironment("LIVE");
        MarketData sandboxQuote = MarketData.builder()
                .symbol("AAPL")
                .bidPrice(new BigDecimal("201.00"))
                .askPrice(new BigDecimal("201.02"))
                .timestamp(System.currentTimeMillis())
                .source("TASTYTRADE_DXLINK")
                .environment("SANDBOX")
                .build();
        scheduler.assignSymbol(7L, "trader-one", liveAccount, "AAPL");

        scheduler.publishTastytradeStreamQuote(sandboxQuote);

        verifyNoInteractions(marketDataService, marketPushService);
    }

    @Test
    void logsRateLimitedQuoteDiagnosticsWithoutAccountOrSymbolData() {
        Logger logger = (Logger) LoggerFactory.getLogger(MarketSchedulerService.class);
        Level previousLevel = logger.getLevel();
        ListAppender<ILoggingEvent> appender = new ListAppender<>();
        appender.start();
        logger.addAppender(appender);
        logger.setLevel(Level.INFO);
        try {
            scheduler.fetchMarketData();
            scheduler.fetchMarketData();

            BrokerAccountDto sandboxAccount = account(42L, "TASTYTRADE", "sandbox-001");
            when(tastytradeClient.getBatchMarketData("sandbox-001", List.of("AAPL")))
                    .thenReturn(Map.of());
            scheduler.assignSymbol(7L, "trader-one", sandboxAccount, "AAPL");
            scheduler.setHighPriority(7L, 42L, "AAPL");
            scheduler.fetchMarketData();
            scheduler.fetchMarketData();

            List<String> messages = appender.list.stream()
                    .map(ILoggingEvent::getFormattedMessage)
                    .toList();
            assertEquals(1, messages.stream()
                    .filter(message -> message.contains("no active subscriptions"))
                    .count());
            List<String> diagnostics = messages.stream()
                    .filter(message -> message.contains("Market quote batch diagnostic"))
                    .toList();
            assertEquals(1, diagnostics.size());
            assertTrue(diagnostics.getFirst().contains("broker=TASTYTRADE"));
            assertTrue(diagnostics.getFirst().contains("requested_count=1"));
            assertTrue(diagnostics.getFirst().contains("returned_count=0"));
            assertFalse(diagnostics.getFirst().contains("sandbox-001"));
            assertFalse(diagnostics.getFirst().contains("AAPL"));
        } finally {
            logger.detachAppender(appender);
            logger.setLevel(previousLevel);
            appender.stop();
        }
    }

    private BrokerAccountDto account(Long id, String brokerCode, String accountNo) {
        BrokerAccountDto account = new BrokerAccountDto();
        account.setId(id);
        account.setBrokerCode(brokerCode);
        account.setAccountNo(accountNo);
        if ("TASTYTRADE".equals(brokerCode)) {
            account.setApiEnvironment("MOCK");
        }
        return account;
    }

    private MarketData quote(String symbol, String lastPrice) {
        return MarketData.builder()
                .symbol(symbol)
                .lastPrice(new BigDecimal(lastPrice))
                .build();
    }
}
