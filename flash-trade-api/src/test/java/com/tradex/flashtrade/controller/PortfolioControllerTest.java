package com.tradex.flashtrade.controller;

import com.tradex.flashtrade.dto.portfolio.OrderResponse;
import com.tradex.flashtrade.dto.portfolio.PositionResponse;
import com.tradex.flashtrade.dto.portfolio.PortfolioSyncStatusResponse;
import com.tradex.flashtrade.entity.OrderSide;
import com.tradex.flashtrade.entity.OrderStatus;
import com.tradex.flashtrade.exception.GlobalExceptionHandler;
import com.tradex.flashtrade.config.SecurityConfig;
import com.tradex.flashtrade.config.ApiJsonConfig;
import com.tradex.flashtrade.security.JwtTokenProvider;
import com.tradex.flashtrade.security.UserDetailsServiceImpl;
import com.tradex.flashtrade.service.PositionAggregatorService;
import com.tradex.flashtrade.service.PortfolioService;
import com.tradex.flashtrade.service.PortfolioSnapshotService;
import com.tradex.flashtrade.service.TokenBlacklistService;
import com.tradex.flashtrade.service.TradeExecutionService;
import com.tradex.flashtrade.service.UserLookupService;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.autoconfigure.security.servlet.SecurityAutoConfiguration;
import org.springframework.boot.autoconfigure.security.servlet.SecurityFilterAutoConfiguration;
import org.springframework.boot.test.autoconfigure.web.servlet.WebMvcTest;
import org.springframework.context.annotation.Import;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.security.test.context.support.WithMockUser;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.List;

import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

@WebMvcTest(
    value = PortfolioController.class,
    excludeAutoConfiguration = {SecurityAutoConfiguration.class, SecurityFilterAutoConfiguration.class}
)
@Import({GlobalExceptionHandler.class, ApiJsonConfig.class, SecurityConfig.class})
@WithMockUser(username = "trader01")
class PortfolioControllerTest {

    @Autowired
    private MockMvc mockMvc;

    @MockitoBean
    private PortfolioService portfolioService;
    @MockitoBean
    private PositionAggregatorService positionAggregatorService;
    @MockitoBean
    private TradeExecutionService tradeExecutionService;
    @MockitoBean
    private PortfolioSnapshotService portfolioSnapshotService;
    @MockitoBean
    private UserLookupService userLookupService;
    @MockitoBean
    private JwtTokenProvider jwtTokenProvider;
    @MockitoBean
    private UserDetailsServiceImpl userDetailsService;
    @MockitoBean
    private TokenBlacklistService tokenBlacklistService;

    // ============================================================
    // GET /api/portfolio/positions
    // ============================================================

    @Test
    @DisplayName("GET /api/portfolio/positions - 成功返回 200 和持仓列表")
    void getPositions_success() throws Exception {
        PositionResponse pos = PositionResponse.builder()
                .id(1L)
                .accountId("ACC001")
                .symbol("AAPL")
                .quantity(new BigDecimal("100.0000"))
                .averageCost(new BigDecimal("150.0000"))
                .currentPrice(new BigDecimal("175.0000"))
                .marketValue(new BigDecimal("17500.0000"))
                .unrealizedPnl(new BigDecimal("2500.0000"))
                .brokerName("schwab")
                .updatedAt(LocalDateTime.now())
                .build();

        when(portfolioSnapshotService.getPositions(anyString(), isNull(), isNull())).thenReturn(List.of(pos));
        when(userLookupService.getUserIdByUsername(anyString())).thenReturn(7L);
        when(positionAggregatorService.deductOpenPlatformFees(eq(7L), eq("ACC001"), anyList()))
                .thenAnswer(invocation -> invocation.getArgument(2));

        mockMvc.perform(get("/api/v1/portfolio/positions"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value("SUCCESS"))
                .andExpect(jsonPath("$.data[0].symbol").value("AAPL"))
                .andExpect(jsonPath("$.data[0].quantity").value(100.0000));
    }

    @Test
    @DisplayName("GET /api/portfolio/positions - 无持仓时返回空数组")
    void getPositions_emptyList() throws Exception {
        when(portfolioSnapshotService.getPositions(anyString(), isNull(), isNull())).thenReturn(List.of());

        mockMvc.perform(get("/api/v1/portfolio/positions"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value("SUCCESS"))
                .andExpect(jsonPath("$.data").isEmpty());
    }

    // ============================================================
    // GET /api/orders
    // ============================================================

    @Test
    @DisplayName("GET /api/orders - 成功返回 200 和订单分页")
    void getOrders_success() throws Exception {
        OrderResponse order = OrderResponse.builder()
                .id(1L)
                .accountId("ACC001")
                .symbol("AAPL")
                .side(OrderSide.BUY)
                .quantity(new BigDecimal("100.0000"))
                .price(new BigDecimal("150.0000"))
                .status(OrderStatus.FILLED)
                .brokerName("schwab")
                .createdAt(LocalDateTime.now())
                .build();

        when(portfolioSnapshotService.getOrders(anyString())).thenReturn(List.of(order));

        mockMvc.perform(get("/api/v1/orders"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value("SUCCESS"))
                .andExpect(jsonPath("$.data.content[0].symbol").value("AAPL"))
                .andExpect(jsonPath("$.data.content[0].status").value("FILLED"));
    }

    @Test
    @DisplayName("GET /api/orders - 带 status 参数时过滤订单")
    void getOrders_withStatus() throws Exception {
        OrderResponse pendingOrder = OrderResponse.builder()
                .symbol("AAPL")
                .side(OrderSide.BUY)
                .status(OrderStatus.PENDING)
                .build();
        when(portfolioSnapshotService.getOrders(anyString())).thenReturn(List.of(pendingOrder));

        mockMvc.perform(get("/api/v1/orders").param("status", "PENDING"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.content[0].status").value("PENDING"));

        verify(portfolioSnapshotService).getOrders(anyString());
    }

    @Test
    @DisplayName("GET /api/portfolio/sync-status - 返回订单与持仓快照状态")
    void getSyncStatus_success() throws Exception {
        when(portfolioSnapshotService.getSyncStatus(anyString())).thenReturn(
                new PortfolioSyncStatusResponse(
                        "TASTYTRADE",
                        new PortfolioSyncStatusResponse.SyncState("SUCCESS", null, null, null),
                        new PortfolioSyncStatusResponse.SyncState("RUNNING", null, null, null)));

        mockMvc.perform(get("/api/v1/portfolio/sync-status"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.broker_name").value("TASTYTRADE"))
                .andExpect(jsonPath("$.data.orders.status").value("SUCCESS"))
                .andExpect(jsonPath("$.data.positions.status").value("RUNNING"));
    }

    @Test
    @DisplayName("GET /api/portfolio/asset-view - 未绑定券商账户时返回空数组")
    void getAssetView_withoutBoundAccountReturnsEmptyList() throws Exception {
        when(portfolioSnapshotService.hasCurrentBoundAccount(anyString())).thenReturn(false);

        mockMvc.perform(get("/api/v1/portfolio/asset-view"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value("SUCCESS"))
                .andExpect(jsonPath("$.data").isEmpty());

        verifyNoInteractions(positionAggregatorService, tradeExecutionService);
    }
}
