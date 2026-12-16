package com.tradex.flashtrade.dto.auth;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

public record TraderLoginRequest(
        @NotBlank(message = "登录 ID 不可为空")
        @Size(max = 50, message = "登录 ID 最多 50 个字符")
        String userId,

        @NotBlank(message = "密码不可为空")
        @Size(min = 6, max = 100, message = "密码长度须在 6~100 字符之间")
        String password
) {}
