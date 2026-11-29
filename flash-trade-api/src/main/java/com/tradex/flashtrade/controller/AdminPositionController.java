package com.tradex.flashtrade.controller;

import com.tradex.flashtrade.dto.admin.BrokerAccountDto;
import com.tradex.flashtrade.dto.admin.AdminCloseAllPositionsPreviewResponse;
import com.tradex.flashtrade.dto.admin.AdminCloseAllPositionsResult;
import com.tradex.flashtrade.dto.admin.AdminCloseAllPositionsExecuteRequest;
import com.tradex.flashtrade.dto.admin.AdminCloseAllPositionsPreviewRequest;
import com.tradex.flashtrade.dto.common.ApiResponse;
import com.tradex.flashtrade.security.ClientIpResolver;
import com.tradex.flashtrade.security.TenantScopeService;
import com.tradex.flashtrade.service.AdminCloseAllPositionsService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.security.SecurityRequirement;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import jakarta.servlet.http.HttpServletRequest;
import org.springframework.http.CacheControl;
import org.springframework.http.ResponseEntity;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RestController;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.OptionalLong;
import java.util.Set;

@RestController
@Tag(name = "仓位管理", description = "管理员仓位监控与平仓接口")
@SecurityRequirement(name = "bearerAuth")
@PreAuthorize("hasAnyRole('ADMIN', 'COMPANY_ADMIN', 'SUPER_ADMIN')")
public class AdminPositionController {

    private final JdbcTemplate jdbc;
    private final TenantScopeService tenantScopeService;
    private final AdminCloseAllPositionsService adminCloseAllPositionsService;
    private final ClientIpResolver clientIpResolver;

    public AdminPositionController(
            JdbcTemplate jdbc,
            TenantScopeService tenantScopeService,
            AdminCloseAllPositionsService adminCloseAllPositionsService,
            ClientIpResolver clientIpResolver) {
        this.jdbc = jdbc;
        this.tenantScopeService = tenantScopeService;
        this.adminCloseAllPositionsService = adminCloseAllPositionsService;
        this.clientIpResolver = clientIpResolver;
    }

    @GetMapping("/positions")
    @Operation(summary = "查询公司范围内的仓位快照",
            description = "公司管理员仅读取本公司账户；平台管理员读取全部公司。账户号脱敏，用户按当前绑定关系识别。")
    public ResponseEntity<ApiResponse<Map<String, List<Map<String, Object>>>>> listPositions() {
        OptionalLong companyScope = tenantScopeService.currentCompanyScope();
        String sql = """
                SELECT a.company_id,
                       c.name AS company_name,
                       a.id AS broker_account_id,
                       a.account_no AS account_id,
                       COALESCE(b.broker_name, b.broker_code) AS broker_name,
                       a.api_environment,
                       u.id AS current_binding_user_id,
                       u.username AS current_binding_username,
                       u.enabled AS current_binding_user_enabled,
                       p.id AS position_id,
                       p.symbol,
                       p.quantity,
                       p.average_cost,
                       p.current_price,
                       p.market_value,
                       p.unrealized_pnl,
                       p.updated_at
                FROM t_broker_account a
                JOIN t_broker b ON b.id = a.broker_id
                JOIN t_company c ON c.id = a.company_id
                LEFT JOIN t_user_broker_account_binding binding
                  ON binding.broker_account_id = a.id
                LEFT JOIN users u
                  ON u.id = binding.user_id
                 AND u.company_id = a.company_id
                LEFT JOIN positions p
                  ON p.account_id = a.account_no
                 AND (UPPER(p.broker_name) = UPPER(b.broker_code)
                   OR UPPER(p.broker_name) = UPPER(b.broker_name))
                """ + (companyScope.isPresent() ? " WHERE a.company_id = ?" : "")
                + " ORDER BY a.company_id, u.username, a.id, p.symbol, p.updated_at DESC, p.id DESC";
        List<Map<String, Object>> rows = companyScope.isPresent()
                ? jdbc.queryForList(sql, companyScope.getAsLong())
                : jdbc.queryForList(sql);
        Map<String, List<Map<String, Object>>> grouped = new LinkedHashMap<>();
        Set<String> seenPositions = new HashSet<>();
        for (Map<String, Object> sourceRow : rows) {
            Map<String, Object> row = new LinkedHashMap<>(sourceRow);
            boolean hasPosition = row.get("position_id") != null;
            row.put("has_position", hasPosition);
            row.remove("position_id");
            if (hasPosition) {
                String positionKey = row.get("broker_account_id") + ":" + row.get("symbol");
                if (!seenPositions.add(positionKey)) {
                    continue;
                }
            }
            Object accountNo = row.get("account_id");
            row.put("account_id", BrokerAccountDto.maskAccountNo(
                    accountNo == null ? null : String.valueOf(accountNo)));

            Object currentBindingUserId = row.get("current_binding_user_id");
            String groupKey = currentBindingUserId == null
                    ? "unbound:" + row.get("broker_account_id")
                    : String.valueOf(currentBindingUserId);
            grouped.computeIfAbsent(groupKey, key -> new ArrayList<>()).add(row);
        }
        return ResponseEntity.ok()
                .cacheControl(CacheControl.noStore())
                .body(ApiResponse.success(grouped));
    }

    @PostMapping("/positions/close_all/preview")
    @Operation(summary = "预览目标用户的全部持仓平仓计划",
            description = "超级管理员可跨公司；风险管理员仅可操作其绑定公司的用户。仅允许 SANDBOX/MOCK，预览不提交订单。")
    public ResponseEntity<ApiResponse<AdminCloseAllPositionsPreviewResponse>>
            previewCloseAllPositions(
                    @Valid @RequestBody AdminCloseAllPositionsPreviewRequest request,
                    HttpServletRequest servletRequest) {
        return ResponseEntity.ok(ApiResponse.success(adminCloseAllPositionsService.preview(
                request.userId(),
                request.clientOperationId(),
                clientIpResolver.resolve(servletRequest),
                servletRequest.getHeader("User-Agent"))));
    }

    @PostMapping("/positions/close_all")
    @Operation(summary = "执行目标用户的全部持仓平仓",
            description = "仅执行已确认的预览指纹；LIVE 账户拒绝，券商受理不代表已成交。")
    public ResponseEntity<ApiResponse<AdminCloseAllPositionsResult>>
            closeAllPositions(
                    @Valid @RequestBody AdminCloseAllPositionsExecuteRequest request,
                    HttpServletRequest servletRequest) {
        return ResponseEntity.ok(ApiResponse.success(adminCloseAllPositionsService.execute(
                request.userId(),
                request.clientOperationId(),
                request.snapshotFingerprint(),
                clientIpResolver.resolve(servletRequest),
                servletRequest.getHeader("User-Agent"))));
    }
}
