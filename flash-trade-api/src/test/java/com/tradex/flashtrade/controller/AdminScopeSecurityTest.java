package com.tradex.flashtrade.controller;

import com.tradex.flashtrade.config.SecurityConfig;
import com.tradex.flashtrade.config.ApiJsonConfig;
import com.tradex.flashtrade.service.AnalyticsService;
import com.tradex.flashtrade.dto.admin.BrokerAccountDto;
import com.tradex.flashtrade.service.AdminUserService;
import com.tradex.flashtrade.service.BrokerAccountService;
import com.tradex.flashtrade.service.BrokerDevAccountService;
import com.tradex.flashtrade.service.RiskService;
import com.tradex.flashtrade.service.UserLookupService;
import com.tradex.flashtrade.security.AdminUserDetailsService;
import com.tradex.flashtrade.security.JwtAuthenticationFilter;
import com.tradex.flashtrade.security.JwtTokenProvider;
import com.tradex.flashtrade.security.UserDetailsServiceImpl;
import com.tradex.flashtrade.security.ClientIpResolver;
import com.tradex.flashtrade.security.ActiveWebSocketSessionRegistry;
import com.tradex.flashtrade.service.AdminCloseAllPositionsService;
import com.tradex.flashtrade.service.CompanyService;
import com.tradex.flashtrade.service.TokenBlacklistService;
import com.tradex.flashtrade.security.TenantScopeService;
import org.springframework.jdbc.core.JdbcTemplate;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.WebMvcTest;
import org.springframework.context.annotation.Import;
import org.springframework.http.HttpHeaders;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.core.userdetails.User;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;

import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.argThat;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.user;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@WebMvcTest({
        AnalyticsController.class,
        CompanyController.class,
        UserAdminController.class,
        BrokerAccountAdminController.class,
        BrokerDevAccountAdminController.class,
        AdminPositionController.class,
        RiskController.class
})
@Import({ApiJsonConfig.class, SecurityConfig.class, JwtAuthenticationFilter.class})
class AdminScopeSecurityTest {

    @Autowired
    private MockMvc mockMvc;

    @MockitoBean
    private CompanyService companyService;

    @MockitoBean
    private AnalyticsService analyticsService;

    @MockitoBean
    private AdminUserService adminUserService;

    @MockitoBean
    private BrokerAccountService brokerAccountService;

    @MockitoBean
    private BrokerDevAccountService brokerDevAccountService;

    @MockitoBean
    private RiskService riskService;

    @MockitoBean
    private UserLookupService userLookupService;

    @MockitoBean
    private JwtTokenProvider jwtTokenProvider;

    @MockitoBean
    private UserDetailsServiceImpl userDetailsService;

    @MockitoBean
    private TokenBlacklistService tokenBlacklistService;

    @MockitoBean
    private AdminUserDetailsService adminUserDetailsService;

    @MockitoBean
    private JdbcTemplate jdbcTemplate;

    @MockitoBean
    private TenantScopeService tenantScopeService;

    @MockitoBean
    private AdminCloseAllPositionsService adminCloseAllPositionsService;

    @MockitoBean
    private ClientIpResolver clientIpResolver;

    @MockitoBean
    private ActiveWebSocketSessionRegistry activeWebSocketSessionRegistry;

    @Test
    void superAdminJwtCanAccessPositionsRoute() throws Exception {
        String token = "test-admin-access-token";
        when(jwtTokenProvider.validateToken(token)).thenReturn(true);
        when(jwtTokenProvider.getUsernameFromToken(token)).thenReturn("platform-admin");
        when(jwtTokenProvider.getAudience(token)).thenReturn(JwtTokenProvider.ADMIN_AUDIENCE);
        when(jwtTokenProvider.getTokenType(token)).thenReturn("access");
        when(tokenBlacklistService.isBlacklisted(token)).thenReturn(false);
        when(adminUserDetailsService.loadUserByUsername("platform-admin"))
                .thenReturn(User.withUsername("platform-admin")
                        .password("unused")
                        .roles("SUPER_ADMIN")
                        .build());
        when(tenantScopeService.currentCompanyScope()).thenReturn(java.util.OptionalLong.empty());
        when(jdbcTemplate.queryForList(anyString())).thenReturn(java.util.List.of());

        mockMvc.perform(get("/positions")
                        .header("Authorization", "Bearer " + token))
                .andExpect(status().isOk());

        verify(adminUserDetailsService).loadUserByUsername("platform-admin");
    }

    @Test
    void companyAdminCanReadPositionsOnlyThroughCompanyScopedQuery() throws Exception {
        when(tenantScopeService.currentCompanyScope()).thenReturn(java.util.OptionalLong.of(42L));
        java.util.Map<String, Object> position = new java.util.LinkedHashMap<>();
        position.put("company_id", 42L);
        position.put("company_name", "North");
        position.put("broker_account_id", 9L);
        position.put("account_id", "broker-account-1234");
        position.put("broker_name", "TASTYTRADE");
        position.put("api_environment", "MOCK");
        position.put("current_binding_user_id", 23L);
        position.put("current_binding_username", "trader");
        position.put("current_binding_user_enabled", true);
        position.put("position_id", 1L);
        position.put("symbol", "AAPL");
        position.put("quantity", 5);
        position.put("average_cost", 100);
        position.put("current_price", 110);
        position.put("market_value", 550);
        position.put("unrealized_pnl", 50);
        position.put("updated_at", java.time.LocalDateTime.now());
        when(jdbcTemplate.queryForList(anyString(), eq(42L)))
                .thenReturn(java.util.List.of(position));

        mockMvc.perform(get("/positions")
                        .with(user("company-admin").roles("COMPANY_ADMIN")))
                .andExpect(status().isOk())
                .andExpect(header().string(HttpHeaders.CACHE_CONTROL, "no-store"))
                .andExpect(jsonPath("$.data['23'][0].company_name").value("North"))
                .andExpect(jsonPath("$.data['23'][0].api_environment").value("MOCK"))
                .andExpect(jsonPath("$.data['23'][0].has_position").value(true))
                .andExpect(jsonPath("$.data['23'][0].account_id")
                        .value(BrokerAccountDto.maskAccountNo("broker-account-1234")));

        verify(jdbcTemplate).queryForList(
                argThat(sql -> sql.contains("a.company_id = ?")),
                eq(42L));
    }

    @Test
    void companyAdminWithoutCompanyScopeCannotReadPositions() throws Exception {
        doThrow(new AccessDeniedException("company scope is not assigned"))
                .when(tenantScopeService)
                .currentCompanyScope();

        mockMvc.perform(get("/positions")
                        .with(user("company-admin").roles("ADMIN")))
                .andExpect(status().isForbidden());

        verifyNoInteractions(jdbcTemplate);
    }

    @Test
    void positionsResponseKeepsCompanyAccountsWithoutPositionRows() throws Exception {
        when(tenantScopeService.currentCompanyScope()).thenReturn(java.util.OptionalLong.of(42L));
        java.util.Map<String, Object> account = new java.util.LinkedHashMap<>();
        account.put("company_id", 42L);
        account.put("company_name", "North");
        account.put("broker_account_id", 9L);
        account.put("account_id", "broker-account-1234");
        account.put("broker_name", "TASTYTRADE");
        account.put("current_binding_user_id", null);
        account.put("current_binding_username", null);
        account.put("current_binding_user_enabled", null);
        account.put("position_id", null);
        account.put("symbol", null);
        account.put("quantity", null);
        account.put("average_cost", null);
        account.put("current_price", null);
        account.put("market_value", null);
        account.put("unrealized_pnl", null);
        account.put("updated_at", null);
        when(jdbcTemplate.queryForList(anyString(), eq(42L)))
                .thenReturn(java.util.List.of(account));

        mockMvc.perform(get("/positions")
                        .with(user("company-admin").roles("COMPANY_ADMIN")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data['unbound:9'][0].has_position").value(false))
                .andExpect(jsonPath("$.data['unbound:9'][0].account_id")
                        .value(BrokerAccountDto.maskAccountNo("broker-account-1234")));
    }

    @Test
    void companyAdminCanReachCloseAllRouteForServiceScopeValidation() throws Exception {
        when(clientIpResolver.resolve(org.mockito.ArgumentMatchers.any())).thenReturn("127.0.0.1");
        mockMvc.perform(post("/positions/close_all")
                        .contentType(org.springframework.http.MediaType.APPLICATION_JSON)
                        .content("{\"user_id\":23,\"client_operation_id\":\"a1b2c3d4e5f6478899aabbccddeeff00\","
                                + "\"snapshot_fingerprint\":\"0123456789abcdef0123456789abcdef"
                                + "0123456789abcdef0123456789abcdef\"}")
                        .with(user("company-admin").roles("COMPANY_ADMIN")))
                .andExpect(status().isOk());

        org.mockito.Mockito.verify(adminCloseAllPositionsService).execute(
                eq(23L),
                eq("a1b2c3d4e5f6478899aabbccddeeff00"),
                eq("0123456789abcdef0123456789abcdef0123456789abcdef0123456789abcdef"),
                eq("127.0.0.1"),
                org.mockito.ArgumentMatchers.isNull());
        verifyNoInteractions(jdbcTemplate);
    }

    @Test
    void traderCannotReachAdminCloseAllRoute() throws Exception {
        mockMvc.perform(post("/positions/close_all")
                        .contentType(org.springframework.http.MediaType.APPLICATION_JSON)
                        .content("{}")
                        .with(user("trader").roles("TRADER")))
                .andExpect(status().isForbidden());

        verifyNoInteractions(adminCloseAllPositionsService, jdbcTemplate);
    }

    @Test
    void adminCannotReadTraderAnalytics() throws Exception {
        mockMvc.perform(get("/api/v1/analytics/pnl/range")
                        .param("from", "2026-10-01")
                        .param("to", "2026-12-01")
                        .with(user("admin").roles("ADMIN")))
                .andExpect(status().isForbidden());

        verifyNoInteractions(analyticsService, userLookupService, jdbcTemplate);
    }

    @ParameterizedTest
    @ValueSource(strings = {"ADMIN", "COMPANY_ADMIN", "SUPER_ADMIN"})
    void companyAdminsCanReachCompanyReadRoute(String role) throws Exception {
        mockMvc.perform(get("/api/v1/admin/companies")
                        .with(user("company-admin").roles(role)))
                .andExpect(status().isOk());

        verify(companyService).listCompanies(0, 20, null);
    }

    @ParameterizedTest
    @ValueSource(strings = {"ADMIN", "COMPANY_ADMIN", "SUPER_ADMIN"})
    void companyAdminsCanReachScopedUserReadRoute(String role) throws Exception {
        mockMvc.perform(get("/users")
                        .with(user("company-admin").roles(role)))
                .andExpect(status().isOk());

        verify(adminUserService).listUsers();
    }

    @ParameterizedTest
    @ValueSource(strings = {"ADMIN", "COMPANY_ADMIN", "SUPER_ADMIN"})
    void companyAdminsCanReachScopedBrokerAccountReadRoute(String role) throws Exception {
        mockMvc.perform(get("/admin/broker-accounts")
                        .with(user("company-admin").roles(role)))
                .andExpect(status().isOk());

        verify(brokerAccountService).listAccounts();
    }

    @Test
    void brokerAccountReadEndpointsReturnMaskedAccountNumbers() throws Exception {
        BrokerAccountDto listAccount = brokerAccount(2L, "broker-account-1234");
        BrokerAccountDto detailAccount = brokerAccount(2L, "broker-account-1234");
        when(brokerAccountService.listAccounts()).thenReturn(java.util.List.of(listAccount));
        when(brokerAccountService.getAccount(2L)).thenReturn(detailAccount);

        mockMvc.perform(get("/admin/broker-accounts")
                        .with(user("company-admin").roles("ADMIN")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data[0].account_no")
                        .value(BrokerAccountDto.maskAccountNo("broker-account-1234")));

        mockMvc.perform(get("/admin/broker-accounts/2")
                        .with(user("company-admin").roles("ADMIN")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.account_no")
                        .value(BrokerAccountDto.maskAccountNo("broker-account-1234")));
    }

    @Test
    void onlyPlatformSuperAdminCanRevealFullBrokerAccountNumber() throws Exception {
        when(brokerAccountService.revealAccountNumber(2L)).thenReturn("broker-account-1234");

        mockMvc.perform(get("/admin/broker-accounts/2/reveal-account-number")
                        .with(user("company-admin").roles("ADMIN")))
                .andExpect(status().isForbidden());

        mockMvc.perform(get("/admin/broker-accounts/2/reveal-account-number")
                        .with(user("platform-admin").roles("SUPER_ADMIN")))
                .andExpect(status().isOk())
                .andExpect(header().string(HttpHeaders.CACHE_CONTROL, "no-store"))
                .andExpect(jsonPath("$.data").value("broker-account-1234"));

        verify(brokerAccountService).revealAccountNumber(2L);
    }

    @Test
    void riskStatusUsesScopedBrokerAccountIdInsteadOfAccountNumber() throws Exception {
        BrokerAccountDto account = brokerAccount(2L, "broker-account-1234");
        when(brokerAccountService.getAccount(2L)).thenReturn(account);
        when(riskService.getRiskStatus("broker-account-1234")).thenReturn("NORMAL");

        mockMvc.perform(get("/admin/risk/status")
                        .param("accountId", "2")
                        .with(user("platform-admin").roles("SUPER_ADMIN")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.account_id").value("2"))
                .andExpect(jsonPath("$.data.risk_status").value("NORMAL"));

        verify(brokerAccountService).getAccount(2L);
        verify(riskService).getRiskStatus("broker-account-1234");
    }

    @Test
    void companyAdminCannotMutateCompany() throws Exception {
        mockMvc.perform(delete("/api/v1/admin/companies/42")
                        .with(user("company-admin").roles("ADMIN")))
                .andExpect(status().isForbidden());

        verifyNoInteractions(companyService);
    }

    @Test
    void companyAdminCannotReadAnotherCompany() throws Exception {
        doThrow(new AccessDeniedException("outside company scope"))
                .when(companyService)
                .getCompany(43L);

        mockMvc.perform(get("/api/v1/admin/companies/43")
                        .with(user("company-admin").roles("COMPANY_ADMIN")))
                .andExpect(status().isForbidden());
    }

    @Test
    void companyAdminCannotMutateUsersOrBrokerAccounts() throws Exception {
        mockMvc.perform(post("/users")
                        .with(user("company-admin").roles("COMPANY_ADMIN")))
                .andExpect(status().isForbidden());
        mockMvc.perform(post("/admin/broker-accounts")
                        .with(user("company-admin").roles("COMPANY_ADMIN")))
                .andExpect(status().isForbidden());

        verifyNoInteractions(adminUserService, brokerAccountService);
    }

    @Test
    void onlyPlatformSuperAdminCanUnbindBrokerAccount() throws Exception {
        mockMvc.perform(delete("/admin/broker-accounts/user/12/bind/91")
                        .with(user("company-admin").roles("COMPANY_ADMIN")))
                .andExpect(status().isForbidden());

        when(brokerAccountService.getAccount(91L)).thenReturn(new BrokerAccountDto());
        mockMvc.perform(delete("/admin/broker-accounts/user/12/bind/91")
                        .with(user("platform-admin").roles("SUPER_ADMIN")))
                .andExpect(status().isOk());

        verify(brokerAccountService).unbindCurrentAccountForUser(12L, 91L);
    }

    @Test
    void onlyPlatformSuperAdminCanAccessBrokerDeveloperAccountManagement() throws Exception {
        mockMvc.perform(get("/admin/broker-dev-accounts")
                        .with(user("company-admin").roles("ADMIN")))
                .andExpect(status().isForbidden());

        mockMvc.perform(get("/admin/broker-dev-accounts")
                        .with(user("platform-admin").roles("SUPER_ADMIN")))
                .andExpect(status().isOk());

        verify(brokerDevAccountService).listAccounts(null, false);
    }

    @ParameterizedTest
    @ValueSource(strings = {"/admin/orders", "/admin/positions"})
    void companyAdminCannotUseUnscopedAdminRoutes(String path) throws Exception {
        mockMvc.perform(get(path)
                        .with(user("company-admin").roles("ADMIN")))
                .andExpect(status().isForbidden());
    }

    private BrokerAccountDto brokerAccount(Long id, String accountNo) {
        BrokerAccountDto account = new BrokerAccountDto();
        account.setId(id);
        account.setAccountNo(accountNo);
        return account;
    }
}
