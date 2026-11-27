package com.tradex.flashtrade.controller;

import java.util.List;

import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import com.tradex.flashtrade.dto.admin.BrokerAccountCandidateDto;
import com.tradex.flashtrade.dto.common.ApiResponse;
import com.tradex.flashtrade.config.BrokerMode;
import com.tradex.flashtrade.exception.BusinessException;
import com.tradex.flashtrade.exception.ErrorCode;
import com.tradex.flashtrade.service.TastytradeAccountDiscoveryService;

import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.security.SecurityRequirement;
import io.swagger.v3.oas.annotations.tags.Tag;

@RestController
@RequestMapping("/admin/broker-accounts")
@PreAuthorize("hasRole('SUPER_ADMIN')")
@SecurityRequirement(name = "bearerAuth")
@Tag(name = "券商账户管理", description = "Tastytrade 账户只读发现接口")
public class TastytradeAccountDiscoveryController {
    private final TastytradeAccountDiscoveryService discoveryService;

    public TastytradeAccountDiscoveryController(TastytradeAccountDiscoveryService discoveryService) {
        this.discoveryService = discoveryService;
    }

    @GetMapping("/discover/tastytrade")
    @Operation(summary = "发现 Tastytrade 账户",
            description = "按指定账户环境只读发现 Tastytrade 账户；不会自动创建或绑定本地账户")
    public ResponseEntity<ApiResponse<List<BrokerAccountCandidateDto>>> discoverTastytradeAccounts(
            @RequestParam String apiEnvironment) {
        BrokerMode mode = switch (apiEnvironment.trim().toUpperCase(java.util.Locale.ROOT)) {
            case "SANDBOX" -> BrokerMode.SANDBOX;
            case "LIVE" -> BrokerMode.PRODUCTION;
            default -> throw new BusinessException(
                    ErrorCode.INVALID_ARGUMENT, "apiEnvironment must be SANDBOX or LIVE");
        };
        return ResponseEntity.ok(ApiResponse.success(discoveryService.discoverAccounts(mode)));
    }
}
