package com.tradex.flashtrade.controller;

import java.util.List;
import java.util.Map;

import org.springframework.http.ResponseEntity;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RestController;

import com.tradex.flashtrade.dto.broker.BrokerConfigResponse;
import com.tradex.flashtrade.dto.broker.BrokerMasterUrlRequest;
import com.tradex.flashtrade.dto.common.ApiResponse;
import com.tradex.flashtrade.service.BrokerConfigService;
import com.tradex.flashtrade.service.PositionAggregatorService;
import com.tradex.flashtrade.service.RiskService;
import com.tradex.flashtrade.service.UserLookupService;

import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.security.SecurityRequirement;
import io.swagger.v3.oas.annotations.tags.Tag;

/**
 * 后台管理接口（TODO-07 MVP）
 * <p>
 * 最低 MVP 实现：
 * <ul>
 *   <li>GET /admin/positions — 返回全部用户仓位（按角色 Scope 过滤，当前 MVP 不过滤）</li>
 *   <li>GET /admin/users — 基础用户列表</li>
 * </ul>
 *
 * <p>所有接口均需 ROLE_ADMIN 权限。
 * 完整 RBAC + Scope 过滤由 TODO-07 后续实装。
 */
@RestController
@RequestMapping("/admin")
@Tag(name = "后台管理", description = "管理员专用接口（需 ADMIN 角色）")
@SecurityRequirement(name = "bearerAuth")
@PreAuthorize("hasAnyRole('ADMIN', 'SUPER_ADMIN')")
public class AdminController {

    private final PositionAggregatorService aggregatorService;
    private final UserLookupService         userLookupService;
    private final RiskService               riskService;
    private final JdbcTemplate              jdbc;
    private final BrokerConfigService       brokerConfigService;

    public AdminController(PositionAggregatorService aggregatorService,
                           UserLookupService userLookupService,
                           RiskService riskService,
                           JdbcTemplate jdbc,
                           BrokerConfigService brokerConfigService) {
        this.aggregatorService = aggregatorService;
        this.userLookupService = userLookupService;
        this.riskService       = riskService;
        this.jdbc              = jdbc;
        this.brokerConfigService = brokerConfigService;
    }

    // -------------------------------------------------------------------------
    // 仓位监控
    // -------------------------------------------------------------------------

    /**
     * 获取全部用户的仓位聚合视图（MVP：无 Scope 过滤）。
     * TODO: 后续按角色 Scope 限制可见账户范围。
     */
    @GetMapping("/positions")
    @Operation(summary = "全量仓位监控", description = "返回所有用户的聚合仓位视图（MVP 版，待接入 RBAC Scope 过滤）")
    public ResponseEntity<ApiResponse<List<Map<String, Object>>>> getAllPositions(
            @RequestParam(required = false) String accountId) {

        String sql = accountId == null
                ? "SELECT * FROM position_snapshot ORDER BY user_id, broker_name, symbol"
                : "SELECT * FROM position_snapshot WHERE account_id = ? ORDER BY symbol";

        List<Map<String, Object>> rows = accountId == null
                ? jdbc.queryForList(sql)
                : jdbc.queryForList(sql, accountId);

        return ResponseEntity.ok(ApiResponse.success(rows));
    }

    // -------------------------------------------------------------------------
    // 用户管理
    // -------------------------------------------------------------------------

    @GetMapping("/users")
    @Operation(summary = "用户列表", description = "返回系统内所有用户（脱敏：不含密码）")
    public ResponseEntity<ApiResponse<List<Map<String, Object>>>> getUsers() {
        String sql = """
                SELECT id, user_name AS username, role, enabled, created_at, updated_at
                  FROM users
                 ORDER BY id
                """;
        return ResponseEntity.ok(ApiResponse.success(jdbc.queryForList(sql)));
    }

    @GetMapping("/brokers/configs")
    @Operation(summary = "券商账户环境选项", description = "返回部署允许的账户环境；不提供全局运行模式设置")
    public ResponseEntity<ApiResponse<List<BrokerConfigResponse>>> getBrokerConfigs() {
        return ResponseEntity.ok(ApiResponse.success(brokerConfigService.listBrokerConfigs()));
    }

    @GetMapping("/brokers/configs/{brokerName}")
    @Operation(summary = "查询券商账户环境选项", description = "根据券商标识获取部署允许的账户环境；不回显券商 API 地址")
    public ResponseEntity<ApiResponse<BrokerConfigResponse>> getBrokerConfig(
            @PathVariable String brokerName) {
        return ResponseEntity.ok(ApiResponse.success(brokerConfigService.getBrokerConfig(brokerName)));
    }

    @PutMapping("/brokers/configs/{brokerName}/urls")
    @Operation(summary = "更新券商 Master URL", description = "由超级管理员维护官方 Mock/Sandbox/Production 基础 URL")
    @PreAuthorize("hasRole('SUPER_ADMIN')")
    public ResponseEntity<ApiResponse<BrokerConfigResponse>> updateBrokerMasterUrls(
            @PathVariable String brokerName,
            @RequestBody BrokerMasterUrlRequest request) {
        return ResponseEntity.ok(ApiResponse.success(
                brokerConfigService.updateMasterUrls(brokerName, request)));
    }

}
