package com.tradex.flashtrade.service;

import com.alibaba.fastjson2.JSON;
import com.tradex.flashtrade.dto.admin.AdminCloseAllPositionsPreviewResponse;
import com.tradex.flashtrade.dto.admin.AdminCloseAllPositionsResult;
import com.tradex.flashtrade.dto.admin.BrokerAccountDto;
import com.tradex.flashtrade.dto.trade.CloseAllPositionsExecutionResponse;
import com.tradex.flashtrade.dto.trade.CloseAllPositionsPreviewResponse;
import com.tradex.flashtrade.entity.OperationLog;
import com.tradex.flashtrade.entity.User;
import com.tradex.flashtrade.config.BrokerMode;
import com.tradex.flashtrade.exception.BusinessException;
import com.tradex.flashtrade.exception.ErrorCode;
import com.tradex.flashtrade.repository.OperationLogRepository;
import com.tradex.flashtrade.repository.UserRepository;
import com.tradex.flashtrade.security.AuthService;
import com.tradex.flashtrade.security.TenantScopeService;
import org.springframework.stereotype.Service;

import java.time.LocalDateTime;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

@Service
public class AdminCloseAllPositionsService {

    private static final String PREVIEW_PATH = "/positions/close_all/preview";
    private static final String EXECUTE_PATH = "/positions/close_all";
    private static final Set<String> ALLOWED_ENVIRONMENTS = Set.of("SANDBOX", "MOCK");

    private final UserRepository userRepository;
    private final BrokerAccountService brokerAccountService;
    private final TradeExecutionService tradeExecutionService;
    private final TenantScopeService tenantScopeService;
    private final BrokerConfigService brokerConfigService;
    private final OperationLogRepository operationLogRepository;
    private final AuthService authService;

    public AdminCloseAllPositionsService(
            UserRepository userRepository,
            BrokerAccountService brokerAccountService,
            TradeExecutionService tradeExecutionService,
            TenantScopeService tenantScopeService,
            BrokerConfigService brokerConfigService,
            OperationLogRepository operationLogRepository,
            AuthService authService) {
        this.userRepository = userRepository;
        this.brokerAccountService = brokerAccountService;
        this.tradeExecutionService = tradeExecutionService;
        this.tenantScopeService = tenantScopeService;
        this.brokerConfigService = brokerConfigService;
        this.operationLogRepository = operationLogRepository;
        this.authService = authService;
    }

    public AdminCloseAllPositionsPreviewResponse preview(
            Long targetUserId,
            String clientOperationId,
            String requestIp,
            String userAgent) {
        TargetAccount target = resolveTarget(targetUserId);
        CloseAllPositionsPreviewResponse preview = tradeExecutionService.previewCloseAllPositions(
                target.user().getUserId(), target.account().getId(), clientOperationId);
        audit(
                "ADMIN_CLOSE_ALL_PREVIEW",
                target,
                Map.of(
                        "clientOperationId", preview.clientOperationId(),
                        "snapshotFingerprint", preview.snapshotFingerprint(),
                        "orderCount", preview.orders().size(),
                        "conflictCount", preview.conflicts().size(),
                        "apiEnvironment", target.account().getApiEnvironment()),
                "生成一键平仓预览，未提交订单",
                200,
                PREVIEW_PATH,
                requestIp,
                userAgent);
        return new AdminCloseAllPositionsPreviewResponse(
                target.user().getId(),
                target.user().getUserId(),
                target.account().getId(),
                target.account().getBrokerName(),
                BrokerAccountDto.maskAccountNo(target.account().getAccountNo()),
                target.account().getApiEnvironment(),
                preview);
    }

    public AdminCloseAllPositionsResult execute(
            Long targetUserId,
            String clientOperationId,
            String snapshotFingerprint,
            String requestIp,
            String userAgent) {
        TargetAccount target = resolveTarget(targetUserId);
        audit(
                "ADMIN_CLOSE_ALL_STARTED",
                target,
                Map.of(
                        "clientOperationId", clientOperationId,
                        "snapshotFingerprint", snapshotFingerprint,
                        "apiEnvironment", target.account().getApiEnvironment()),
                "管理员确认一键平仓，开始重新核验持仓",
                200,
                EXECUTE_PATH,
                requestIp,
                userAgent);

        CloseAllPositionsExecutionResponse execution;
        try {
            execution = tradeExecutionService.executeCloseAllPositions(
                    target.user().getUsername(),
                    target.account().getId(),
                    clientOperationId,
                    snapshotFingerprint);
        } catch (RuntimeException exception) {
            try {
                audit(
                        "ADMIN_CLOSE_ALL_UNCONFIRMED",
                        target,
                        Map.of(
                                "clientOperationId", clientOperationId,
                                "outcome", "UNKNOWN"),
                        "平仓执行未确认；须核对券商订单，禁止盲目重试",
                        500,
                        EXECUTE_PATH,
                        requestIp,
                        userAgent);
            } catch (RuntimeException auditException) {
                exception.addSuppressed(auditException);
            }
            throw exception;
        }

        audit(
                execution.allAccepted() ? "ADMIN_CLOSE_ALL_ACCEPTED" : "ADMIN_CLOSE_ALL_UNCONFIRMED",
                target,
                Map.of(
                        "clientOperationId", execution.clientOperationId(),
                        "allAccepted", execution.allAccepted(),
                        "resultCount", execution.results().size()),
                execution.allAccepted()
                        ? "券商已受理全部平仓委托，成交状态仍待确认"
                        : "平仓执行部分或全部未确认；须核对券商订单，禁止盲目重试",
                200,
                EXECUTE_PATH,
                requestIp,
                userAgent);

        return new AdminCloseAllPositionsResult(
                target.user().getId(),
                target.user().getUsername(),
                target.account().getId(),
                target.account().getBrokerName(),
                BrokerAccountDto.maskAccountNo(target.account().getAccountNo()),
                target.account().getApiEnvironment(),
                execution);
    }

    private TargetAccount resolveTarget(Long targetUserId) {
        User user = userRepository.findById(targetUserId)
                .orElseThrow(() -> new BusinessException(ErrorCode.RESOURCE_NOT_FOUND, "用户不存在"));
        tenantScopeService.assertCompanyAccess(user.getCompanyId());
        BrokerAccountDto account = brokerAccountService.getCurrentAccountForUser(user.getId());
        if (!user.getId().equals(account.getCurrentBindingUserId())
                || !user.getCompanyId().equals(account.getCompanyId())) {
            throw new BusinessException(ErrorCode.ACCESS_DENIED);
        }
        String apiEnvironment = account.getApiEnvironment();
        String normalizedEnvironment = apiEnvironment == null
                ? ""
                : apiEnvironment.toUpperCase(Locale.ROOT);
        if (!ALLOWED_ENVIRONMENTS.contains(normalizedEnvironment)) {
            throw new BusinessException(
                    ErrorCode.ACCESS_DENIED,
                    "管理员一键平仓仅允许 SANDBOX 或 MOCK 账户；LIVE 账户已禁止");
        }
        String brokerCode = account.getBrokerCode();
        if (brokerCode == null || brokerCode.isBlank()) {
            throw new BusinessException(ErrorCode.BROKER_UNAVAILABLE, "券商账户未关联有效券商");
        }
        if ("TASTYTRADE".equalsIgnoreCase(brokerCode)) {
            BrokerMode accountMode = "SANDBOX".equals(normalizedEnvironment)
                    ? BrokerMode.SANDBOX
                    : BrokerMode.MOCK;
            brokerConfigService.requireAccountMode(brokerCode, accountMode);
        } else if (!"MOCK".equals(normalizedEnvironment)
                || brokerConfigService.getEffectiveMode(brokerCode) != BrokerMode.MOCK) {
            throw new BusinessException(
                    ErrorCode.BROKER_UNAVAILABLE,
                    "当前券商尚未启用真实 SANDBOX 平仓；仅 MOCK 环境可用");
        }
        return new TargetAccount(user, account);
    }

    private void audit(
            String operation,
            TargetAccount target,
            Map<String, Object> details,
            String summary,
            int httpStatus,
            String requestPath,
            String requestIp,
            String userAgent) {
        OperationLog entry = OperationLog.builder()
                .operatorId(authService.getCurrentUserId())
                .identityType("ADMIN")
                .operatorUsername(authService.getCurrentUsername())
                .operation(operation)
                .targetType("USER")
                .targetId(target.user().getId())
                .targetName(target.user().getUsername())
                .newValue(JSON.toJSONString(details))
                .changeSummary(summary)
                .requestIp(requestIp)
                .requestPath(requestPath)
                .requestMethod("POST")
                .httpStatus(httpStatus)
                .userAgent(truncate(userAgent, 500))
                .createdAt(LocalDateTime.now())
                .build();
        operationLogRepository.saveAndFlush(entry);
    }

    private String truncate(String value, int maxLength) {
        return value == null || value.length() <= maxLength
                ? value
                : value.substring(0, maxLength);
    }

    private record TargetAccount(User user, BrokerAccountDto account) {
    }
}
