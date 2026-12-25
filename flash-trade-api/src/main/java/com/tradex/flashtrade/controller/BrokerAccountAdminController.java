package com.tradex.flashtrade.controller;

import java.util.List;

import org.springframework.http.CacheControl;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import com.tradex.flashtrade.dto.admin.BrokerAccountDto;
import com.tradex.flashtrade.dto.admin.BrokerAccountRequest;
import com.tradex.flashtrade.dto.common.ApiResponse;
import com.tradex.flashtrade.security.ActiveWebSocketSessionRegistry;
import com.tradex.flashtrade.service.BrokerAccountService;

import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.security.SecurityRequirement;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;

@RestController
@RequestMapping("/admin/broker-accounts")
@Tag(name = "券商账户管理", description = "管理员券商账户 CRUD 接口")
@SecurityRequirement(name = "bearerAuth")
@PreAuthorize("hasAnyRole('ADMIN', 'COMPANY_ADMIN', 'SUPER_ADMIN')")
public class BrokerAccountAdminController {

    private final BrokerAccountService brokerAccountService;
    private final ActiveWebSocketSessionRegistry webSocketSessionRegistry;

    public BrokerAccountAdminController(
            BrokerAccountService brokerAccountService,
            ActiveWebSocketSessionRegistry webSocketSessionRegistry) {
        this.brokerAccountService = brokerAccountService;
        this.webSocketSessionRegistry = webSocketSessionRegistry;
    }

    @GetMapping
    @Operation(summary = "券商账户列表", description = "按公司 Scope 查询账户记录及其独立的当前绑定状态")
    public ResponseEntity<ApiResponse<List<BrokerAccountDto>>> listBrokerAccounts() {
        return ResponseEntity.ok(ApiResponse.success(
                brokerAccountService.listAccounts().stream().map(this::maskAccountNo).toList()));
    }

    @GetMapping("/{id}")
    @Operation(summary = "查询券商账户", description = "根据券商账户 ID 返回脱敏信息")
    public ResponseEntity<ApiResponse<BrokerAccountDto>> getBrokerAccount(@PathVariable Long id) {
        return ResponseEntity.ok(ApiResponse.success(maskAccountNo(brokerAccountService.getAccount(id))));
    }

    @GetMapping("/{id}/reveal-account-number")
    @PreAuthorize("hasRole('SUPER_ADMIN')")
    @Operation(summary = "揭示完整券商账户号",
            description = "仅平台超级管理员可查看；调用记录在 API 审计日志中，响应禁止缓存")
    public ResponseEntity<ApiResponse<String>> revealAccountNumber(@PathVariable Long id) {
        return ResponseEntity.ok()
                .cacheControl(CacheControl.noStore())
                .body(ApiResponse.success(brokerAccountService.revealAccountNumber(id)));
    }

    @PostMapping
    @PreAuthorize("hasRole('SUPER_ADMIN')")
    @Operation(summary = "创建券商账户", description = "按公司 Scope 创建未绑定账户记录；不选择用户或创建当前绑定")
    public ResponseEntity<ApiResponse<BrokerAccountDto>> createBrokerAccount(
            @Valid @RequestBody BrokerAccountRequest request) {
        return ResponseEntity.ok(ApiResponse.success(maskAccountNo(brokerAccountService.createAccount(request))));
    }

    @PutMapping("/{id}")
    @PreAuthorize("hasRole('SUPER_ADMIN')")
    @Operation(summary = "更新券商账户",
            description = "更新账户类型、状态、开发者账号及当前环境凭证；券商和 API 环境创建后不可修改")
    public ResponseEntity<ApiResponse<BrokerAccountDto>> updateBrokerAccount(
            @PathVariable Long id,
            @Valid @RequestBody BrokerAccountRequest request) {
        BrokerAccountDto account = brokerAccountService.updateAccount(id, request);
        disconnectBoundUser(account);
        return ResponseEntity.ok(ApiResponse.success(maskAccountNo(account)));
    }

    @DeleteMapping("/{id}")
    @PreAuthorize("hasRole('SUPER_ADMIN')")
    @Operation(summary = "停用券商账户", description = "将指定券商账户状态标记为 CLOSED")
    public ResponseEntity<ApiResponse<Void>> deleteBrokerAccount(@PathVariable Long id) {
        BrokerAccountDto account = brokerAccountService.getAccount(id);
        brokerAccountService.deleteAccount(id);
        disconnectBoundUser(account);
        return ResponseEntity.ok(ApiResponse.success(null));
    }

    @GetMapping("/user/{userId}/current")
    @Operation(summary = "获取用户当前绑定的券商账户", description = "查询指定用户当前绑定的券商账户信息")
    public ResponseEntity<ApiResponse<BrokerAccountDto>> getCurrentAccountForUser(@PathVariable Long userId) {
        return ResponseEntity.ok(ApiResponse.success(
                maskAccountNo(brokerAccountService.getCurrentAccountForUser(userId))));
    }

    @PostMapping("/user/{userId}/bind/{accountId}")
    @PreAuthorize("hasRole('SUPER_ADMIN')")
    @Operation(summary = "用户切换/绑定券商账户",
            description = "为启用用户设置同一启用公司内的 ACTIVE 账户；用户和账户两端各最多一个当前绑定")
    public ResponseEntity<ApiResponse<BrokerAccountDto>> setCurrentAccountForUser(
            @PathVariable Long userId,
            @PathVariable Long accountId) {
        BrokerAccountDto account = brokerAccountService.setCurrentAccountForUser(userId, accountId);
        disconnectBoundUser(account);
        return ResponseEntity.ok(ApiResponse.success(maskAccountNo(account)));
    }

    @DeleteMapping("/user/{userId}/bind/{accountId}")
    @PreAuthorize("hasRole('SUPER_ADMIN')")
    @Operation(summary = "解除用户当前券商账户绑定",
            description = "只清除用户的当前绑定，不删除或修改券商账户记录")
    public ResponseEntity<ApiResponse<Void>> unbindCurrentAccountForUser(
            @PathVariable Long userId,
            @PathVariable Long accountId) {
        BrokerAccountDto account = brokerAccountService.getAccount(accountId);
        brokerAccountService.unbindCurrentAccountForUser(userId, accountId);
        if (userId.equals(account.getCurrentBindingUserId())) {
            disconnectBoundUser(account);
        }
        return ResponseEntity.ok(ApiResponse.success(null));
    }

    private void disconnectBoundUser(BrokerAccountDto account) {
        if (account.getCurrentBindingUsername() != null) {
            webSocketSessionRegistry.disconnectUserSessions(
                    account.getCurrentBindingUsername());
        }
    }

    private BrokerAccountDto maskAccountNo(BrokerAccountDto account) {
        account.setAccountNo(BrokerAccountDto.maskAccountNo(account.getAccountNo()));
        return account;
    }
}
