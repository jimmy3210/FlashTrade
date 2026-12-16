package com.tradex.flashtrade.controller;

import com.tradex.flashtrade.dto.common.ApiResponse;
import com.tradex.flashtrade.dto.analytics.PnlRangeResponse;
import com.tradex.flashtrade.service.AnalyticsService;
import com.tradex.flashtrade.service.UserLookupService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.security.SecurityRequirement;
import io.swagger.v3.oas.annotations.tags.Tag;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.http.ResponseEntity;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.core.userdetails.UserDetails;
import org.springframework.web.bind.annotation.*;

import java.time.LocalDate;
import java.util.List;
import java.util.Map;

/**
 * 历史盈亏分析接口（TODO-05 残り）
 * <p>
 * 提供对 {@code t_daily_pnl_stock} 和 {@code t_daily_pnl_account} 的查询。
 */
@RestController
@RequestMapping("/api/v1/analytics")
@PreAuthorize("hasRole('TRADER')")
@Tag(name = "历史分析", description = "每日盈亏快照查询")
@SecurityRequirement(name = "bearerAuth")
public class AnalyticsController {

    private final JdbcTemplate      jdbc;
    private final UserLookupService userLookupService;
    private final AnalyticsService analyticsService;

    public AnalyticsController(
            JdbcTemplate jdbc,
            UserLookupService userLookupService,
            AnalyticsService analyticsService) {
        this.jdbc             = jdbc;
        this.userLookupService = userLookupService;
        this.analyticsService = analyticsService;
    }

    /**
     * 查询指定日期的账户每日汇总盈亏。
     *
     * @param date 日期（格式 yyyy-MM-dd，默认今日）
     */
    @GetMapping("/pnl/daily")
    @Operation(summary = "账户每日汇总盈亏", description = "返回当前用户所有账户在指定日期的总盈亏快照")
    public ResponseEntity<ApiResponse<List<Map<String, Object>>>> getDailyAccountPnl(
            @AuthenticationPrincipal UserDetails userDetails,
            @RequestParam(required = false)
            @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate date) {

        if (date == null) date = LocalDate.now();

        Long userId = userLookupService.getUserIdByUsername(userDetails.getUsername());

        // 通过 positions 表关联账户 ID 所属用户
        String sql = """
                SELECT a.*
                  FROM t_daily_pnl_account a
                 WHERE a.snapshot_date = ?
                   AND a.broker_account_id IN (
                       SELECT DISTINCT p.account_id FROM positions p WHERE p.user_id = ?
                   )
                 ORDER BY a.broker_account_id
                """;

        List<Map<String, Object>> rows = jdbc.queryForList(sql, date, userId);
        return ResponseEntity.ok(ApiResponse.success(rows));
    }

    /**
     * 查询指定日期的个股盈亏明细。
     *
     * @param date     日期（格式 yyyy-MM-dd，默认今日）
     * @param symbol   可选，过滤特定股票
     * @param accountId 可选，过滤特定账户
     */
    @GetMapping("/pnl/daily/stocks")
    @Operation(summary = "个股每日盈亏明细", description = "返回当前用户所有持仓股票在指定日期的盈亏快照")
    public ResponseEntity<ApiResponse<List<Map<String, Object>>>> getDailyStockPnl(
            @AuthenticationPrincipal UserDetails userDetails,
            @RequestParam(required = false)
            @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate date,
            @RequestParam(required = false) String symbol,
            @RequestParam(required = false) String accountId) {

        if (date == null) date = LocalDate.now();

        Long userId = userLookupService.getUserIdByUsername(userDetails.getUsername());

        StringBuilder sql = new StringBuilder("""
                SELECT s.*
                  FROM t_daily_pnl_stock s
                 WHERE s.snapshot_date = ?
                   AND s.broker_account_id IN (
                       SELECT DISTINCT p.account_id FROM positions p WHERE p.user_id = ?
                   )
                """);

        java.util.List<Object> params = new java.util.ArrayList<>();
        params.add(date);
        params.add(userId);

        if (symbol != null && !symbol.isBlank()) {
            sql.append(" AND s.symbol = ?");
            params.add(symbol.toUpperCase());
        }
        if (accountId != null && !accountId.isBlank()) {
            sql.append(" AND s.broker_account_id = ?");
            params.add(accountId);
        }
        sql.append(" ORDER BY s.broker_account_id, s.symbol");

        List<Map<String, Object>> rows = jdbc.queryForList(sql.toString(), params.toArray());
        return ResponseEntity.ok(ApiResponse.success(rows));
    }

    /**
     * 查询账户在一段时间内的每日汇总盈亏（折线图数据源）。
     *
     * @param from 开始日期（包含）
     * @param to   结束日期（包含）
     */
    @GetMapping("/pnl/range")
    @Operation(summary = "日期范围盈亏趋势", description = "返回当前用户最近三个月内的每日账户盈亏快照")
    public ResponseEntity<ApiResponse<PnlRangeResponse>> getPnlRange(
            @AuthenticationPrincipal UserDetails userDetails,
            @RequestParam @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate from,
            @RequestParam @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate to) {

        Long userId = userLookupService.getUserIdByUsername(userDetails.getUsername());
        return ResponseEntity.ok(
                ApiResponse.success(analyticsService.getPnlRange(userId, from, to)));
    }

    @GetMapping("/pnl/month")
    @Operation(summary = "按月查询业绩", description = "按快照时区返回当前月或之前两个月的每日账户盈亏快照")
    public ResponseEntity<ApiResponse<PnlRangeResponse>> getPnlMonth(
            @AuthenticationPrincipal UserDetails userDetails,
            @RequestParam(name = "months_ago", defaultValue = "0") int monthsAgo) {

        Long userId = userLookupService.getUserIdByUsername(userDetails.getUsername());
        return ResponseEntity.ok(
                ApiResponse.success(analyticsService.getPnlMonth(userId, monthsAgo)));
    }
}
