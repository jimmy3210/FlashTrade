package com.tradex.flashtrade.dto.admin;

import io.swagger.v3.oas.annotations.media.Schema;
import com.fasterxml.jackson.annotation.JsonIgnore;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Positive;
import jakarta.validation.constraints.Size;
import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.Digits;

import java.math.BigDecimal;

@Schema(description = "创建 / 更新用户请求")
public class UserCreateRequest {

    @Schema(description = "登录 ID")
    @NotBlank
    @Size(max = 50, message = "登录 ID 最多 50 个字符")
    private String userId;

    @Schema(description = "用户名")
    @NotBlank
    @Size(max = 50, message = "用户名最多 50 个字符")
    private String username;

    @Schema(description = "已废弃：请通过券商账户管理接口绑定，不可通过用户管理接口设置", deprecated = true)
    private String accountUserId;

    @Schema(description = "已废弃：请通过券商账户管理接口绑定，不可通过用户管理接口设置", deprecated = true)
    private String brokerName;

    @Schema(description = "所属公司 ID")
    @NotNull
    @Positive
    private Long companyId;

    @Schema(description = "密码（新建必填，编辑时若不修改可留空）")
    @Pattern(
            regexp = "^(?:$|(?=.*[a-z])(?=.*[A-Z])(?=.*\\d)(?=.*[^A-Za-z0-9\\s]).{12,100})$",
            message = "密码须至少 12 位，并包含小写字母、至少一个大写字母、数字和特殊字符")
    private String password;

    @Schema(description = "用户专属平台手续费（美元/股），空值使用系统默认费率；0 表示免平台费", example = "0.004")
    @DecimalMin(value = "0.0", message = "每股平台费不能为负数")
    @Digits(integer = 4, fraction = 8, message = "每股平台费最多 4 位整数、8 位小数")
    private BigDecimal platformFeePerShare;
    private boolean platformFeePerShareSpecified;

    public String getUserId() { return userId; }
    public void setUserId(String userId) { this.userId = userId; }

    public String getUsername() { return username; }
    public void setUsername(String username) { this.username = username; }

    public String getAccountUserId() { return accountUserId; }
    public void setAccountUserId(String accountUserId) { this.accountUserId = accountUserId; }

    public String getBrokerName() { return brokerName; }
    public void setBrokerName(String brokerName) { this.brokerName = brokerName; }

    public Long getCompanyId() { return companyId; }
    public void setCompanyId(Long companyId) { this.companyId = companyId; }

    public String getPassword() { return password; }
    public void setPassword(String password) { this.password = password; }

    public BigDecimal getPlatformFeePerShare() { return platformFeePerShare; }
    public void setPlatformFeePerShare(BigDecimal platformFeePerShare) {
        this.platformFeePerShare = platformFeePerShare;
        this.platformFeePerShareSpecified = true;
    }

    @JsonIgnore
    public boolean isPlatformFeePerShareSpecified() { return platformFeePerShareSpecified; }
}
