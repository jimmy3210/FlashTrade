package com.tradex.flashtrade.dto.auth;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

public record UpdateTraderProfileRequest(
        @NotBlank(message = "表示名不可为空")
        @Size(max = 50, message = "表示名最多 50 个字符")
        String username
) {}
