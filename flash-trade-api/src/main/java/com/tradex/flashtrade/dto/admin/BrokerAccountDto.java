package com.tradex.flashtrade.dto.admin;

import io.swagger.v3.oas.annotations.media.Schema;

@Schema(description = "券商账户 DTO")
public class BrokerAccountDto {

    @Schema(description = "券商账户 ID")
    private Long id;

    @Schema(description = "账户所属公司 ID")
    private Long companyId;

    @Schema(description = "账户所属公司名称")
    private String companyName;

    @Schema(description = "券商 ID")
    private Long brokerId;

    @Schema(description = "券商编码")
    private String brokerCode;

    @Schema(description = "券商名称")
    private String brokerName;

    @Schema(description = "券商账户号；常规 API 脱敏，完整值仅可通过超级管理员揭示接口获取")
    private String accountNo;

    @Schema(description = "账户类型，CASH 或 MARGIN")
    private String accountType;

    @Schema(description = "账户状态，ACTIVE/SUSPENDED/CLOSED")
    private String status;

    @Schema(description = "开发者账号 ID")
    private Long devAccountId;

    @Schema(description = "账户 API 环境；Tastytrade 支持 MOCK/SANDBOX/LIVE，其他券商当前仅支持 MOCK")
    private String apiEnvironment;

    @Schema(description = "当前绑定的用户名")
    private String currentBindingUsername;

    @Schema(description = "当前绑定的用户 ID")
    private Long currentBindingUserId;

    public Long getId() { return id; }
    public void setId(Long id) { this.id = id; }

    public Long getCompanyId() { return companyId; }
    public void setCompanyId(Long companyId) { this.companyId = companyId; }

    public String getCompanyName() { return companyName; }
    public void setCompanyName(String companyName) { this.companyName = companyName; }

    public Long getBrokerId() { return brokerId; }
    public void setBrokerId(Long brokerId) { this.brokerId = brokerId; }

    public String getBrokerCode() { return brokerCode; }
    public void setBrokerCode(String brokerCode) { this.brokerCode = brokerCode; }

    public String getBrokerName() { return brokerName; }
    public void setBrokerName(String brokerName) { this.brokerName = brokerName; }

    public String getAccountNo() { return accountNo; }
    public void setAccountNo(String accountNo) { this.accountNo = accountNo; }

    public String getAccountType() { return accountType; }
    public void setAccountType(String accountType) { this.accountType = accountType; }

    public String getStatus() { return status; }
    public void setStatus(String status) { this.status = status; }

    public Long getDevAccountId() { return devAccountId; }
    public void setDevAccountId(Long devAccountId) { this.devAccountId = devAccountId; }

    public String getApiEnvironment() { return apiEnvironment; }
    public void setApiEnvironment(String apiEnvironment) { this.apiEnvironment = apiEnvironment; }

    public String getCurrentBindingUsername() { return currentBindingUsername; }
    public void setCurrentBindingUsername(String currentBindingUsername) { this.currentBindingUsername = currentBindingUsername; }

    public Long getCurrentBindingUserId() { return currentBindingUserId; }
    public void setCurrentBindingUserId(Long currentBindingUserId) { this.currentBindingUserId = currentBindingUserId; }

    public static String maskAccountNo(String accountNo) {
        if (accountNo == null || accountNo.isBlank()) {
            return "—";
        }
        return accountNo.length() <= 4
                ? "••••"
                : "•".repeat(Math.min(accountNo.length() - 4, 8)) + accountNo.substring(accountNo.length() - 4);
    }
}
