package com.tradex.flashtrade.dto.admin;

import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;

@Schema(description = "修改用户密码请求")
public class UserPasswordRequest {

    @Schema(description = "新密码；不得与用户名或登录 ID 相同，且不得包含长度至少 4 位的完整用户名或登录 ID")
    @NotBlank
    @Size(min = 12, max = 100, message = "密码长度须在 12~100 字符之间")
    @Pattern(
            regexp = "^(?=.*[a-z])(?=.*[A-Z])(?=.*\\d)(?=.*[^A-Za-z0-9\\s]).{12,100}$",
            message = "密码须包含小写字母、至少一个大写字母、数字和特殊字符")
    private String password;

    public String getPassword() { return password; }
    public void setPassword(String password) { this.password = password; }
}
