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
import java.math.RoundingMode;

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

    @Schema(description = "密码（新建必填，编辑时若不修改可留空；不得与用户名或登录 ID 相同，且不得包含长度至少 4 位的完整用户名或登录 ID）")
    @Pattern(
            regexp = "^(?:$|(?=.*[a-z])(?=.*[A-Z])(?=.*\\d)(?=.*[^A-Za-z0-9\\s]).{12,100})$",
            message = "密码须至少 12 位，并包含小写字母、至少一个大写字母、数字和特殊字符")
    private String password;

    @Schema(description = "用户专属平台手续费（美元/10,000 股），空值使用系统默认费率；0 表示免平台费",
            example = "40")
    @DecimalMin(value = "0.0", message = "每 10,000 股平台费不能为负数")
    @Digits(integer = 8, fraction = 4, message = "每 10,000 股平台费最多 8 位整数、4 位小数")
    private BigDecimal platformFeePer10000Shares;
    private boolean platformFeePer10000SharesSpecified;

    @Schema(description = "旧版兼容字段：用户专属平台手续费（美元/股）", example = "0.004",
            deprecated = true)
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

    public BigDecimal getPlatformFeePer10000Shares() { return platformFeePer10000Shares; }
    public void setPlatformFeePer10000Shares(BigDecimal platformFeePer10000Shares) {
        this.platformFeePer10000Shares = platformFeePer10000Shares;
        this.platformFeePer10000SharesSpecified = true;
    }

    @Deprecated
    public BigDecimal getPlatformFeePerShare() { return platformFeePerShare; }
    @Deprecated
    public void setPlatformFeePerShare(BigDecimal platformFeePerShare) {
        this.platformFeePerShare = platformFeePerShare;
        this.platformFeePerShareSpecified = true;
    }

    @JsonIgnore
    public boolean isPlatformFeePerShareSpecified() { return platformFeePerShareSpecified; }

    @JsonIgnore
    public boolean isPlatformFeePer10000SharesSpecified() {
        return platformFeePer10000SharesSpecified;
    }

    @JsonIgnore
    public boolean isPlatformFeeRateSpecified() {
        return platformFeePer10000SharesSpecified || platformFeePerShareSpecified;
    }

    @JsonIgnore
    public BigDecimal getRequestedPlatformFeePer10000Shares() {
        if (platformFeePer10000SharesSpecified && platformFeePerShareSpecified) {
            throw new IllegalStateException("新旧平台手续费字段不能同时设置");
        }
        if (platformFeePer10000SharesSpecified) {
            return platformFeePer10000Shares;
        }
        if (platformFeePerShareSpecified && platformFeePerShare != null) {
            return platformFeePerShare.movePointRight(4).setScale(4, RoundingMode.UNNECESSARY);
        }
        return null;
    }
}
