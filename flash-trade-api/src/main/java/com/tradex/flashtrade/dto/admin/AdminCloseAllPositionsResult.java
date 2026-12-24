package com.tradex.flashtrade.dto.admin;

import com.tradex.flashtrade.dto.trade.CloseAllPositionsExecutionResponse;

public record AdminCloseAllPositionsResult(
        Long userId,
        String username,
        Long brokerAccountId,
        String brokerName,
        String maskedAccountNo,
        String apiEnvironment,
        CloseAllPositionsExecutionResponse execution) {
}
