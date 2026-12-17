package com.tradex.flashtrade.controller;

import com.tradex.flashtrade.dto.admin.BrokerDevAccountCreateRequest;
import com.tradex.flashtrade.dto.admin.BrokerDevAccountResponse;
import com.tradex.flashtrade.dto.admin.BrokerDevAccountUpdateRequest;
import com.tradex.flashtrade.dto.admin.BrokerOptionResponse;
import com.tradex.flashtrade.dto.common.ApiResponse;
import com.tradex.flashtrade.service.BrokerDevAccountService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.security.SecurityRequirement;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;

@RestController
@RequestMapping("/admin/broker-dev-accounts")
@Tag(name = "券商开发者账号管理", description = "仅平台超级管理员可管理的加密凭据记录")
@SecurityRequirement(name = "bearerAuth")
@PreAuthorize("hasRole('SUPER_ADMIN')")
public class BrokerDevAccountAdminController {

    private final BrokerDevAccountService service;

    public BrokerDevAccountAdminController(BrokerDevAccountService service) {
        this.service = service;
    }

    @GetMapping("/brokers")
    @Operation(summary = "可选券商", description = "从券商主数据返回已启用的券商")
    public ResponseEntity<ApiResponse<List<BrokerOptionResponse>>> listBrokers() {
        return ResponseEntity.ok(ApiResponse.success(service.listBrokers()));
    }

    @GetMapping
    @Operation(summary = "开发者账号列表", description = "仅返回凭据配置状态，不返回凭据")
    public ResponseEntity<ApiResponse<List<BrokerDevAccountResponse>>> listAccounts(
            @RequestParam(required = false) Long brokerId,
            @RequestParam(defaultValue = "false") boolean includeInactive) {
        return ResponseEntity.ok(ApiResponse.success(service.listAccounts(brokerId, includeInactive)));
    }

    @GetMapping("/{id}")
    @Operation(summary = "开发者账号详情", description = "不返回 App Key 或 App Secret")
    public ResponseEntity<ApiResponse<BrokerDevAccountResponse>> getAccount(@PathVariable Long id) {
        return ResponseEntity.ok(ApiResponse.success(service.getAccount(id)));
    }

    @PostMapping
    @Operation(summary = "创建开发者账号", description = "凭据使用 AES-GCM 加密后保存")
    public ResponseEntity<ApiResponse<BrokerDevAccountResponse>> createAccount(
            @Valid @RequestBody BrokerDevAccountCreateRequest request) {
        return ResponseEntity.ok(ApiResponse.success(service.createAccount(request)));
    }

    @PutMapping("/{id}")
    @Operation(summary = "更新开发者账号", description = "凭据字段留空时保持原值")
    public ResponseEntity<ApiResponse<BrokerDevAccountResponse>> updateAccount(
            @PathVariable Long id,
            @Valid @RequestBody BrokerDevAccountUpdateRequest request) {
        return ResponseEntity.ok(ApiResponse.success(service.updateAccount(id, request)));
    }

    @DeleteMapping("/{id}")
    @Operation(summary = "删除开发者账号", description = "被券商账户引用时拒绝删除")
    public ResponseEntity<ApiResponse<Void>> deleteAccount(@PathVariable Long id) {
        service.deleteAccount(id);
        return ResponseEntity.ok(ApiResponse.success(null));
    }
}
