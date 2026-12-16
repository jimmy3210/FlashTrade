package com.tradex.flashtrade.dto.auth;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

public record ChangePasswordRequest(
        @NotBlank(message = "当前密码不可为空")
        @Size(max = 100, message = "当前密码最多 100 个字符")
        String currentPassword,

        @NotBlank(message = "新密码不可为空")
        @Size(min = 6, max = 100, message = "密码长度须在 6~100 字符之间")
        String newPassword
) {
}
