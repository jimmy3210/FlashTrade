package com.tradex.flashtrade.dto.admin;

import com.tradex.flashtrade.dto.trade.CloseAllPositionsPreviewResponse;

public record AdminCloseAllPositionsPreviewResponse(
        Long userId,
        String username,
        Long brokerAccountId,
        String brokerName,
        String maskedAccountNo,
        String apiEnvironment,
        CloseAllPositionsPreviewResponse preview) {
}
