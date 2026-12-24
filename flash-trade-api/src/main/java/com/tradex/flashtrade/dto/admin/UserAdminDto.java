package com.tradex.flashtrade.dto.admin;

import io.swagger.v3.oas.annotations.media.Schema;

import java.math.BigDecimal;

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

    @Schema(description = "用户专属平台手续费，空值表示使用系统默认费率", example = "0.004")
    private BigDecimal platformFeePerShare;

    @Schema(description = "系统默认平台手续费", example = "0.004")
    private BigDecimal defaultPlatformFeePerShare;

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

    public BigDecimal getPlatformFeePerShare() { return platformFeePerShare; }
    public void setPlatformFeePerShare(BigDecimal platformFeePerShare) {
        this.platformFeePerShare = platformFeePerShare;
    }

    public BigDecimal getDefaultPlatformFeePerShare() { return defaultPlatformFeePerShare; }
    public void setDefaultPlatformFeePerShare(BigDecimal defaultPlatformFeePerShare) {
        this.defaultPlatformFeePerShare = defaultPlatformFeePerShare;
    }
}
