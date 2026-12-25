package com.tradex.flashtrade.dto.auth;

import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;

public record ChangePasswordRequest(
        @NotBlank(message = "当前密码不可为空")
        @Size(max = 100, message = "当前密码最多 100 个字符")
        String currentPassword,

        @NotBlank(message = "新密码不可为空")
        @Size(min = 12, max = 100, message = "密码长度须在 12~100 字符之间")
        @Pattern(
                regexp = "^(?=.*[a-z])(?=.*[A-Z])(?=.*\\d)(?=.*[^A-Za-z0-9\\s]).{12,100}$",
                message = "密码须包含小写字母、至少一个大写字母、数字和特殊字符")
        @Schema(description = "新密码；不得与用户名或登录 ID 相同，且不得包含长度至少 4 位的完整用户名或登录 ID")
        String newPassword
) {
}
