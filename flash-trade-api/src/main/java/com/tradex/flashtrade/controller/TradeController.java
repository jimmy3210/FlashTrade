package com.tradex.flashtrade.controller;

import java.time.LocalDate;
import java.util.List;

import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.core.userdetails.UserDetails;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import com.tradex.flashtrade.broker.dto.BrokerOrder;
import com.tradex.flashtrade.broker.dto.OrderRequest;
import com.tradex.flashtrade.broker.dto.PlaceOrderResult;
import com.tradex.flashtrade.broker.dto.BrokerOrderPreview;
import com.tradex.flashtrade.broker.dto.ComplexOrderRequest;
import com.tradex.flashtrade.broker.dto.BrokerAccountSummary;
import com.tradex.flashtrade.broker.dto.BrokerTradingStatus;
import com.tradex.flashtrade.broker.dto.OrderValidityWindow;
import com.tradex.flashtrade.broker.dto.BalanceSnapshotTimeOfDay;
import com.tradex.flashtrade.broker.dto.BrokerBalanceSnapshot;
import com.tradex.flashtrade.dto.admin.BrokerAccountDto;
import com.tradex.flashtrade.dto.common.ApiResponse;
import com.tradex.flashtrade.dto.trade.CloseAllPositionsExecuteRequest;
import com.tradex.flashtrade.dto.trade.CloseAllPositionsExecutionResponse;
import com.tradex.flashtrade.dto.trade.CloseAllPositionsPreviewRequest;
import com.tradex.flashtrade.dto.trade.CloseAllPositionsPreviewResponse;
import com.tradex.flashtrade.dto.trade.CloseAllConflictCancellationRequest;
import com.tradex.flashtrade.dto.trade.CloseAllConflictCancellationResponse;
import com.tradex.flashtrade.exception.BusinessException;
import com.tradex.flashtrade.exception.ErrorCode;
import com.tradex.flashtrade.service.BrokerAccountService;
import com.tradex.flashtrade.service.TradeExecutionService;
import com.tradex.flashtrade.service.UserLookupService;

import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.security.SecurityRequirement;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;

/**
 * 交易执行接口
 * <p>
 * 提供下单、撤单、查询委托状态三个端点。
 */
@RestController
@RequestMapping("/api/v1/trade")
@Tag(name = "交易操作", description = "下单 / 撤单 / 委托状态查询 / 当前账户查询")
@SecurityRequirement(name = "bearerAuth")
public class TradeController {

    private final TradeExecutionService tradeExecutionService;
    private final BrokerAccountService brokerAccountService;
    private final UserLookupService userLookupService;

    public TradeController(TradeExecutionService tradeExecutionService,
                         BrokerAccountService brokerAccountService,
                         UserLookupService userLookupService) {
        this.tradeExecutionService = tradeExecutionService;
        this.brokerAccountService = brokerAccountService;
        this.userLookupService = userLookupService;
    }

    @PostMapping("/positions/close-all/preview")
    @Operation(summary = "预览全部持仓平仓计划",
            description = "实时读取当前账户持仓及订单；无同标的冲突时逐笔执行券商预览，不会提交交易订单。")
    public ResponseEntity<ApiResponse<CloseAllPositionsPreviewResponse>> previewCloseAllPositions(
            @AuthenticationPrincipal UserDetails userDetails,
            @RequestParam(required = false) Long accountId,
            @Valid @RequestBody CloseAllPositionsPreviewRequest request) {
        return ResponseEntity.ok(ApiResponse.success(
                tradeExecutionService.previewCloseAllPositions(
                        userDetails.getUsername(), accountId, request.clientOperationId())));
    }

    @PostMapping("/positions/close-all/cancel-conflicts")
    @Operation(summary = "撤销一键平仓的同标的冲突订单",
            description = "仅处理预览指纹对应、当前用户账户内已持久化的同标的订单；撤单后直接核验一次终态，未确认时停止且不重试。")
    public ResponseEntity<ApiResponse<CloseAllConflictCancellationResponse>> cancelCloseAllConflicts(
            @AuthenticationPrincipal UserDetails userDetails,
            @RequestParam(required = false) Long accountId,
            @Valid @RequestBody CloseAllConflictCancellationRequest request) {
        return ResponseEntity.ok(ApiResponse.success(
                tradeExecutionService.cancelCloseAllConflicts(
                        userDetails.getUsername(),
                        accountId,
                        request.clientOperationId(),
                        request.snapshotFingerprint(),
                        request.conflictFingerprint())));
    }

    @PostMapping("/positions/close-all")
    @Operation(summary = "执行全部持仓平仓",
            description = "仅执行用户已确认的预览指纹；串行提交市价 DAY 平仓委托，停止于首个未确认结果。")
    public ResponseEntity<ApiResponse<CloseAllPositionsExecutionResponse>> executeCloseAllPositions(
            @AuthenticationPrincipal UserDetails userDetails,
            @RequestParam(required = false) Long accountId,
            @Valid @RequestBody CloseAllPositionsExecuteRequest request) {
        return ResponseEntity.ok(ApiResponse.success(
                tradeExecutionService.executeCloseAllPositions(
                        userDetails.getUsername(),
                        accountId,
                        request.clientOperationId(),
                        request.snapshotFingerprint())));
    }

    /**
     * 下单
     *
     * @param accountId 本系统券商账户 ID；省略时使用后台绑定的当前账户
     * @param request   下单请求体
     */
    @PostMapping("/order")
    @Operation(summary = "下单",
               description = "向已绑定账户发送买入或卖出委托。省略 positionEffect 时，后端依据券商当前持仓推断开平；跨越持仓时先提交平仓，再在平仓获受理后提交剩余开仓部分。明确拒绝会保存为 REJECTED 并返回失败；仅券商结果不明时返回 ORDER_RESULT_UNCONFIRMED。accountId 为本系统账户 ID；支持 clientOrderId 幂等控制。")
    public ResponseEntity<ApiResponse<PlaceOrderResult>> placeOrder(
            @AuthenticationPrincipal UserDetails userDetails,
            @RequestParam(required = false) Long accountId,
            @Valid @RequestBody OrderRequest request) {
        PlaceOrderResult result = tradeExecutionService.placeOrder(
                userDetails.getUsername(), accountId, request);
        if (!result.isSuccess()) {
            if (result.isOutcomeUnknown()) {
                throw new BusinessException(
                        ErrorCode.ORDER_RESULT_UNCONFIRMED,
                        result.getMessage() == null
                                ? ErrorCode.ORDER_RESULT_UNCONFIRMED.getMessage()
                                : result.getMessage());
            }
            throw new BusinessException(
                    ErrorCode.INVALID_ARGUMENT,
                    result.getMessage() == null ? "订单提交失败" : result.getMessage());
        }
        return ResponseEntity.ok(ApiResponse.success(result));
    }

    /**
     * 撤单
     *
     * @param accountId       账户 ID
     * @param externalOrderId 券商侧委托 ID
     */
    @DeleteMapping("/order/{externalOrderId}")
    @Operation(summary = "撤单",
            description = "撤销当前用户账户中已持久化的未成交委托；accountId 如提供，必须为本系统账户 ID。"
                    + "成功响应仅表示撤单请求已受理，最终状态需通过委托状态查询确认。")
    public ResponseEntity<ApiResponse<Void>> cancelOrder(
            @AuthenticationPrincipal UserDetails userDetails,
            @RequestParam(required = false) Long accountId,
            @PathVariable String externalOrderId) {
        tradeExecutionService.cancelOrder(userDetails.getUsername(), accountId, externalOrderId);
        return ResponseEntity.ok(ApiResponse.success(null));
    }

    /**
     * 查询单笔委托状态（实时，直接调用券商 API）
     */
    @GetMapping("/order/{externalOrderId}/status")
    @Operation(summary = "查询委托状态", description = "实时查询已绑定账户委托的最新状态；accountId 如提供，必须为本系统账户 ID。")
    public ResponseEntity<ApiResponse<BrokerOrder>> getOrderStatus(
            @AuthenticationPrincipal UserDetails userDetails,
            @RequestParam(required = false) Long accountId,
            @PathVariable String externalOrderId) {
        BrokerOrder order = tradeExecutionService.getOrderStatus(
                userDetails.getUsername(), accountId, externalOrderId);
        return ResponseEntity.ok(ApiResponse.success(order));
    }

    @PostMapping("/order/preview")
    @Operation(summary = "下单预览（Dry Run）",
               description = "验证 Tastytrade 订单，不提交券商委托。")
    public ResponseEntity<ApiResponse<BrokerOrderPreview>> previewOrder(
            @AuthenticationPrincipal UserDetails userDetails,
            @RequestParam(required = false) Long accountId,
            @Valid @RequestBody OrderRequest request) {
        BrokerOrderPreview preview = tradeExecutionService.previewOrder(
                userDetails.getUsername(), accountId, request);
        return ResponseEntity.ok(ApiResponse.success(preview));
    }

    @PutMapping("/order/{externalOrderId}")
    @Operation(summary = "改单（Cancel/Replace）",
            description = "仅改单当前用户账户中已持久化且券商确认仍未成交的委托。"
                    + "Tastytrade 当前仅支持调整单腿股票订单的限价/市价类型、价格和有效期，不允许修改合约、方向或数量。"
                    + "请求成功仅表示券商已受理；在重新查询确认前，本地订单保持待核对状态。")
    public ResponseEntity<ApiResponse<PlaceOrderResult>> replaceOrder(
            @AuthenticationPrincipal UserDetails userDetails,
            @RequestParam(required = false) Long accountId,
            @PathVariable String externalOrderId,
            @Valid @RequestBody OrderRequest request) {
        PlaceOrderResult result = tradeExecutionService.replaceOrder(
                userDetails.getUsername(), accountId, externalOrderId, request);
        if (!result.isSuccess()) {
            throw new BusinessException(ErrorCode.ORDER_RESULT_UNCONFIRMED);
        }
        return ResponseEntity.ok(ApiResponse.success(result));
    }

    @PostMapping("/complex-order")
    @Operation(summary = "提交复杂订单",
               description = "提交 Tastytrade OTOCO 或其他受支持的复杂订单结构。")
    public ResponseEntity<ApiResponse<PlaceOrderResult>> placeComplexOrder(
            @AuthenticationPrincipal UserDetails userDetails,
            @RequestParam(required = false) Long accountId,
            @Valid @RequestBody ComplexOrderRequest request) {
        PlaceOrderResult result = tradeExecutionService.placeComplexOrder(
                userDetails.getUsername(), accountId, request);
        if (!result.isSuccess()) {
            throw new BusinessException(ErrorCode.ORDER_RESULT_UNCONFIRMED);
        }
        return ResponseEntity.ok(ApiResponse.success(result));
    }

    @DeleteMapping("/complex-order/{externalComplexOrderId}")
    @Operation(summary = "撤销复杂订单")
    public ResponseEntity<ApiResponse<Void>> cancelComplexOrder(
            @AuthenticationPrincipal UserDetails userDetails,
            @RequestParam(required = false) Long accountId,
            @PathVariable String externalComplexOrderId) {
        tradeExecutionService.cancelComplexOrder(
                userDetails.getUsername(), accountId, externalComplexOrderId);
        return ResponseEntity.ok(ApiResponse.success(null));
    }

    /**
     * 获取当前用户绑定的券商账户及 API 环境
     * 客户端用于确定使用 LIVE 或 SANDBOX 端点
     */
    @GetMapping("/current-account")
    @Operation(summary = "获取用户当前账户", description = "查询当前登录用户绑定的券商账户及其 API 环境（LIVE/SANDBOX）")
    public ResponseEntity<ApiResponse<BrokerAccountDto>> getCurrentAccount(
            @AuthenticationPrincipal UserDetails userDetails) {
        Long userId = userLookupService.getUserIdByUsername(userDetails.getUsername());
        BrokerAccountDto account = brokerAccountService.getCurrentAccountForUser(userId);
        account.setAccountNo(BrokerAccountDto.maskAccountNo(account.getAccountNo()));
        return ResponseEntity.ok(ApiResponse.success(account));
    }

    @GetMapping("/current-account/summary")
    @Operation(summary = "获取券商账户余额摘要")
    public ResponseEntity<ApiResponse<BrokerAccountSummary>> getAccountSummary(
            @AuthenticationPrincipal UserDetails userDetails,
            @RequestParam(required = false) Long accountId) {
        return ResponseEntity.ok(ApiResponse.success(
                tradeExecutionService.getAccountSummary(userDetails.getUsername(), accountId)));
    }

    @GetMapping("/current-account/trading-status")
    @Operation(summary = "获取券商账户交易状态")
    public ResponseEntity<ApiResponse<BrokerTradingStatus>> getTradingStatus(
            @AuthenticationPrincipal UserDetails userDetails,
            @RequestParam(required = false) Long accountId) {
        return ResponseEntity.ok(ApiResponse.success(
                tradeExecutionService.getTradingStatus(userDetails.getUsername(), accountId)));
    }

    @GetMapping("/current-account/order-validity")
    @Operation(summary = "获取当前订单有效时段")
    public ResponseEntity<ApiResponse<OrderValidityWindow>> getOrderValidityWindow(
            @AuthenticationPrincipal UserDetails userDetails,
            @RequestParam(required = false) Long accountId) {
        return ResponseEntity.ok(ApiResponse.success(
                tradeExecutionService.getOrderValidityWindow(
                        userDetails.getUsername(), accountId)));
    }

    @GetMapping("/current-account/balance-snapshots")
    @Operation(summary = "查询当前账户余额快照",
            description = "按日期和时点查询当前登录用户绑定的 Tastytrade 账户余额快照")
    public ResponseEntity<ApiResponse<List<BrokerBalanceSnapshot>>> getBalanceSnapshots(
            @AuthenticationPrincipal UserDetails userDetails,
            @RequestParam(required = false) Long accountId,
            @RequestParam("snapshot-date") @DateTimeFormat(iso = DateTimeFormat.ISO.DATE)
                    LocalDate snapshotDate,
            @RequestParam("time-of-day") BalanceSnapshotTimeOfDay timeOfDay) {
        return ResponseEntity.ok(ApiResponse.success(
                tradeExecutionService.getBalanceSnapshots(
                        userDetails.getUsername(), accountId, snapshotDate, timeOfDay)));
    }
}
