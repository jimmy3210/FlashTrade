package com.tradex.flashtrade.dto.admin;

import io.swagger.v3.oas.annotations.media.Schema;

import java.math.BigDecimal;
import java.math.RoundingMode;

@Schema(description = "管理员用户列表 DTO")
public class UserAdminDto {

    @Schema(description = "用户 ID")
    private Long userId;

    @Schema(description = "用户名")
    private String username;

    @Schema(description = "登录 ID")
    private String loginId;

    @Schema(description = "当前绑定的券商账户号，脱敏显示")
    private String accountUserId;

    @Schema(description = "券商名称")
    private String brokerName;

    @Schema(description = "所属公司 ID")
    private Long companyId;

    @Schema(description = "所属公司名称")
    private String companyName;

    @Schema(description = "用户角色")
    private String role;

    @Schema(description = "启用状态，0=启用，1=停用")
    private Integer deleteFlag;

    @Schema(description = "用户专属平台手续费（美元/10,000 股），空值表示使用系统默认费率", example = "40")
    private BigDecimal platformFeePer10000Shares;

    @Schema(description = "当前生效的系统默认平台手续费（美元/10,000 股）", example = "40")
    private BigDecimal defaultPlatformFeePer10000Shares;

    public UserAdminDto() {}

    public Long getUserId() { return userId; }
    public void setUserId(Long userId) { this.userId = userId; }

    public String getUsername() { return username; }
    public void setUsername(String username) { this.username = username; }

    public String getLoginId() { return loginId; }
    public void setLoginId(String loginId) { this.loginId = loginId; }

    public String getAccountUserId() { return accountUserId; }
    public void setAccountUserId(String accountUserId) { this.accountUserId = accountUserId; }

    public String getBrokerName() { return brokerName; }
    public void setBrokerName(String brokerName) { this.brokerName = brokerName; }

    public Long getCompanyId() { return companyId; }
    public void setCompanyId(Long companyId) { this.companyId = companyId; }

    public String getCompanyName() { return companyName; }
    public void setCompanyName(String companyName) { this.companyName = companyName; }

    public String getRole() { return role; }
    public void setRole(String role) { this.role = role; }

    public Integer getDeleteFlag() { return deleteFlag; }
    public void setDeleteFlag(Integer deleteFlag) { this.deleteFlag = deleteFlag; }

    public BigDecimal getPlatformFeePer10000Shares() { return platformFeePer10000Shares; }
    public void setPlatformFeePer10000Shares(BigDecimal platformFeePer10000Shares) {
        this.platformFeePer10000Shares = platformFeePer10000Shares;
    }

    public BigDecimal getDefaultPlatformFeePer10000Shares() {
        return defaultPlatformFeePer10000Shares;
    }
    public void setDefaultPlatformFeePer10000Shares(BigDecimal defaultPlatformFeePer10000Shares) {
        this.defaultPlatformFeePer10000Shares = defaultPlatformFeePer10000Shares;
    }

    @Deprecated
    @Schema(description = "旧版兼容字段：用户专属平台手续费（美元/股）", example = "0.004",
            deprecated = true)
    public BigDecimal getPlatformFeePerShare() {
        return platformFeePer10000Shares == null
                ? null
                : platformFeePer10000Shares.movePointLeft(4).setScale(8);
    }
    @Deprecated
    public void setPlatformFeePerShare(BigDecimal platformFeePerShare) {
        this.platformFeePer10000Shares = platformFeePerShare == null
                ? null
                : platformFeePerShare.movePointRight(4).setScale(4, RoundingMode.UNNECESSARY);
    }

    @Deprecated
    @Schema(description = "旧版兼容字段：系统默认平台手续费（美元/股）", example = "0.004",
            deprecated = true)
    public BigDecimal getDefaultPlatformFeePerShare() {
        return defaultPlatformFeePer10000Shares == null
                ? null
                : defaultPlatformFeePer10000Shares.movePointLeft(4).setScale(8);
    }
    @Deprecated
    public void setDefaultPlatformFeePerShare(BigDecimal defaultPlatformFeePerShare) {
        this.defaultPlatformFeePer10000Shares = defaultPlatformFeePerShare == null
                ? null
                : defaultPlatformFeePerShare.movePointRight(4).setScale(4, RoundingMode.UNNECESSARY);
    }
}
