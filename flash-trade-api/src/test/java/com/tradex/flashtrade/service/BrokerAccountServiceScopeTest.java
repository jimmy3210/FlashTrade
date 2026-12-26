package com.tradex.flashtrade.service;

import com.tradex.flashtrade.config.BrokerMode;
import com.tradex.flashtrade.dto.admin.BrokerAccountDto;
import com.tradex.flashtrade.dto.admin.BrokerAccountRequest;
import com.tradex.flashtrade.exception.BusinessException;
import com.tradex.flashtrade.security.TenantScopeService;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.ArgumentMatchers;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.RowMapper;
import org.springframework.security.access.AccessDeniedException;

import java.util.List;
import java.util.Map;
import java.util.OptionalLong;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.contains;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class BrokerAccountServiceScopeTest {

    @Mock
    private JdbcTemplate jdbc;

    @Mock
    private TenantScopeService tenantScopeService;

    @Mock
    private BrokerAccountCredentialStore credentialStore;

    @Test
    void tradierAccessTokenLookupUsesAccountEnvironmentAndCredentialType() {
        BrokerAccountService service = new BrokerAccountService(
                jdbc,
                tenantScopeService,
                null,
                null,
                null,
                null,
                credentialStore,
                null);
        when(credentialStore.getAccessTokenForBrokerAccount(
                "TRADIER", "tradier-account", "SANDBOX", "ACCESS_TOKEN"))
                .thenReturn("sandbox-account-token");
        when(credentialStore.getAccessTokenForBrokerAccount(
                "TRADIER", "tradier-account", "LIVE", "ACCESS_TOKEN"))
                .thenReturn("live-account-token");

        assertThat(service.getTradierAccessTokenForAccount(
                "tradier-account", BrokerMode.SANDBOX))
                .isEqualTo("sandbox-account-token");
        assertThat(service.getTradierAccessTokenForAccount(
                "tradier-account", BrokerMode.PRODUCTION))
                .isEqualTo("live-account-token");
    }

    @Test
    void accountListIsFilteredByAccountCompanyAndBindingIdentity() {
        BrokerAccountService service = new BrokerAccountService(jdbc, tenantScopeService);
        when(tenantScopeService.currentCompanyScope()).thenReturn(OptionalLong.of(42L));
        when(jdbc.query(anyString(), ArgumentMatchers.<RowMapper<BrokerAccountDto>>any(), eq(42L)))
                .thenReturn(List.of());

        assertThat(service.listAccounts()).isEmpty();

        verify(jdbc).query(
                contains("WHERE a.company_id = ?"),
                ArgumentMatchers.<RowMapper<BrokerAccountDto>>any(),
                eq(42L));
        verify(jdbc).query(
                contains("u_bind.company_id = a.company_id"),
                ArgumentMatchers.<RowMapper<BrokerAccountDto>>any(),
                eq(42L));
        verify(jdbc).query(
                contains("u_bind.id AS current_binding_user_id"),
                ArgumentMatchers.<RowMapper<BrokerAccountDto>>any(),
                eq(42L));
        verify(jdbc).query(
                contains("u_bind.user_name AS current_binding_user"),
                ArgumentMatchers.<RowMapper<BrokerAccountDto>>any(),
                eq(42L));
        verify(jdbc).query(
                contains("LEFT JOIN t_user_broker_account_binding binding"),
                ArgumentMatchers.<RowMapper<BrokerAccountDto>>any(),
                eq(42L));
    }

    @Test
    void accountDetailsOutsideCompanyScopeAreNotFound() {
        BrokerAccountService service = new BrokerAccountService(jdbc, tenantScopeService);
        when(tenantScopeService.currentCompanyScope()).thenReturn(OptionalLong.of(42L));
        when(jdbc.query(anyString(), ArgumentMatchers.<RowMapper<BrokerAccountDto>>any(), eq(91L), eq(42L)))
                .thenReturn(List.of());

        assertThatThrownBy(() -> service.getAccount(91L))
                .isInstanceOf(BusinessException.class);

        verify(jdbc).query(
                contains("WHERE a.id = ? AND a.company_id = ?"),
                ArgumentMatchers.<RowMapper<BrokerAccountDto>>any(),
                eq(91L),
                eq(42L));
    }

    @Test
    void accountNumberRevealRequiresPlatformAdmin() {
        BrokerAccountService service = new BrokerAccountService(jdbc, tenantScopeService);
        doThrow(new AccessDeniedException("platform administrator required"))
                .when(tenantScopeService)
                .requirePlatformAdmin();

        assertThatThrownBy(() -> service.revealAccountNumber(91L))
                .isInstanceOf(AccessDeniedException.class);

        verifyNoInteractions(jdbc);
    }

    @Test
    void accountUpdateRejectsChangingReadOnlyAccountNumber() {
        BrokerAccountService service = new BrokerAccountService(jdbc, tenantScopeService);
        BrokerAccountDto existing = account(91L, 42L, "ACTIVE");
        existing.setAccountNo("account-actual-001");
        BrokerAccountRequest request = new BrokerAccountRequest();
        request.setAccountNo("different-account");
        request.setBrokerName("SCHWAB");
        request.setAccountType("CASH");
        request.setStatus("ACTIVE");
        request.setApiEnvironment("MOCK");
        request.setCompanyId(42L);
        when(tenantScopeService.currentCompanyScope()).thenReturn(OptionalLong.empty());
        when(jdbc.query(anyString(), ArgumentMatchers.<RowMapper<BrokerAccountDto>>any(), eq(91L)))
                .thenReturn(List.of(existing));

        assertThatThrownBy(() -> service.updateAccount(91L, request))
                .isInstanceOf(BusinessException.class)
                .hasMessageContaining("只读字段");

        verify(jdbc, org.mockito.Mockito.never()).update(anyString(), any(Object[].class));
    }

    @Test
    void accountUpdatePreservesAccountNumberWhenRequestContainsMaskedValue() {
        BrokerAccountService service = new BrokerAccountService(jdbc, tenantScopeService);
        String accountNo = "account-actual-001";
        BrokerAccountDto existing = account(91L, 42L, "ACTIVE");
        existing.setAccountNo(accountNo);
        BrokerAccountDto updated = account(91L, 42L, "ACTIVE");
        updated.setAccountNo(accountNo);
        BrokerAccountRequest request = new BrokerAccountRequest();
        request.setAccountNo(BrokerAccountDto.maskAccountNo(accountNo));
        request.setBrokerName("SCHWAB");
        request.setAccountType("CASH");
        request.setStatus("ACTIVE");
        request.setApiEnvironment("MOCK");
        request.setCompanyId(42L);
        when(tenantScopeService.currentCompanyScope()).thenReturn(OptionalLong.empty());
        when(jdbc.query(anyString(), ArgumentMatchers.<RowMapper<BrokerAccountDto>>any(), eq(91L)))
                .thenReturn(List.of(existing), List.of(updated));
        when(jdbc.queryForList(contains("FROM t_broker WHERE"),
                eq("schwab"), eq("schwab")))
                .thenReturn(List.of(Map.of("id", 3L)));
        when(jdbc.update(contains("UPDATE t_broker_account SET account_type = ?"), any(Object[].class)))
                .thenReturn(1);

        service.updateAccount(91L, request);

        ArgumentCaptor<Object[]> updateArguments = ArgumentCaptor.forClass(Object[].class);
        verify(jdbc).update(contains("UPDATE t_broker_account SET account_type = ?"), updateArguments.capture());
        assertThat(updateArguments.getValue()).containsExactly("CASH", "ACTIVE", null, 91L);
    }

    @Test
    void accountUpdateRejectsChangingBoundBroker() {
        BrokerAccountService service = new BrokerAccountService(jdbc, tenantScopeService);
        BrokerAccountDto existing = account(91L, 42L, "ACTIVE");
        existing.setAccountNo("account-actual-001");
        BrokerAccountRequest request = updateRequest(existing, "TRADIER", "SANDBOX");
        when(tenantScopeService.currentCompanyScope()).thenReturn(OptionalLong.empty());
        when(jdbc.query(anyString(), ArgumentMatchers.<RowMapper<BrokerAccountDto>>any(), eq(91L)))
                .thenReturn(List.of(existing));
        when(jdbc.queryForList(contains("FROM t_broker WHERE"), eq("tradier"), eq("tradier")))
                .thenReturn(List.of(Map.of("id", 7L)));

        assertThatThrownBy(() -> service.updateAccount(91L, request))
                .isInstanceOf(BusinessException.class)
                .hasMessageContaining("创建成功后绑定的券商不可修改");

        verify(jdbc, org.mockito.Mockito.never()).update(anyString(), any(Object[].class));
    }

    @Test
    void accountUpdateRejectsChangingBoundEnvironment() {
        BrokerAccountService service = new BrokerAccountService(jdbc, tenantScopeService);
        BrokerAccountDto existing = account(91L, 42L, "ACTIVE");
        existing.setBrokerId(7L);
        existing.setBrokerCode("TRADIER");
        existing.setBrokerName("Tradier");
        existing.setApiEnvironment("SANDBOX");
        existing.setAccountNo("account-actual-001");
        BrokerAccountRequest request = updateRequest(existing, "TRADIER", "LIVE");
        when(tenantScopeService.currentCompanyScope()).thenReturn(OptionalLong.empty());
        when(jdbc.query(anyString(), ArgumentMatchers.<RowMapper<BrokerAccountDto>>any(), eq(91L)))
                .thenReturn(List.of(existing));
        when(jdbc.queryForList(contains("FROM t_broker WHERE"), eq("tradier"), eq("tradier")))
                .thenReturn(List.of(Map.of("id", 7L)));

        assertThatThrownBy(() -> service.updateAccount(91L, request))
                .isInstanceOf(BusinessException.class)
                .hasMessageContaining("创建成功后绑定的 API 环境不可修改");

        verify(jdbc, org.mockito.Mockito.never()).update(anyString(), any(Object[].class));
    }

    @Test
    void accountUpdateRejectsLegacyAccountWithMissingEnvironment() {
        BrokerAccountService service = new BrokerAccountService(jdbc, tenantScopeService);
        BrokerAccountDto existing = account(91L, 42L, "ACTIVE");
        existing.setBrokerId(7L);
        existing.setBrokerCode("TASTYTRADE");
        existing.setBrokerName("Tastytrade");
        existing.setApiEnvironment(null);
        existing.setAccountNo("account-actual-001");
        BrokerAccountRequest request = updateRequest(existing, "TASTYTRADE", "LIVE");
        when(tenantScopeService.currentCompanyScope()).thenReturn(OptionalLong.empty());
        when(jdbc.query(anyString(), ArgumentMatchers.<RowMapper<BrokerAccountDto>>any(), eq(91L)))
                .thenReturn(List.of(existing));
        when(jdbc.queryForList(contains("FROM t_broker WHERE"), eq("tastytrade"), eq("tastytrade")))
                .thenReturn(List.of(Map.of("id", 7L)));

        assertThatThrownBy(() -> service.updateAccount(91L, request))
                .isInstanceOf(BusinessException.class)
                .hasMessageContaining("缺少有效的 API 环境");

        verify(jdbc, org.mockito.Mockito.never()).update(anyString(), any(Object[].class));
    }

    @Test
    void nonTastytradeAccountRejectsUnimplementedExternalEnvironment() {
        BrokerAccountService service = new BrokerAccountService(jdbc, tenantScopeService);
        BrokerAccountRequest request = new BrokerAccountRequest();
        request.setBrokerName("SCHWAB");
        request.setApiEnvironment("LIVE");

        assertThatThrownBy(() -> service.createAccount(request))
                .isInstanceOf(BusinessException.class)
                .hasMessageContaining("其他券商尚未接入");

        verifyNoInteractions(jdbc);
    }

    @Test
    void currentAccountLookupUsesBindingAndAccountCompanyScopes() {
        BrokerAccountService service = new BrokerAccountService(jdbc, tenantScopeService);
        when(tenantScopeService.currentCompanyScopeForUser(12L)).thenReturn(OptionalLong.of(42L));
        when(jdbc.query(anyString(), ArgumentMatchers.<RowMapper<BrokerAccountDto>>any(), eq(12L), eq(42L)))
                .thenReturn(List.of());

        assertThatThrownBy(() -> service.getCurrentAccountForUser(12L))
                .isInstanceOf(BusinessException.class);

        verify(jdbc).query(
                contains("WHERE u_bind.id = ? AND u_bind.enabled = 1 AND a.company_id = u_bind.company_id " +
                        "AND (SELECT COUNT(1) FROM t_user_broker_account_binding other_binding " +
                        "WHERE other_binding.broker_account_id = a.id) = 1 " +
                        "AND a.company_id = ?"),
                ArgumentMatchers.<RowMapper<BrokerAccountDto>>any(),
                eq(12L),
                eq(42L));
    }

    @Test
    void currentAccountLookupForTraderDoesNotRequireAdministrativeCompanyScope() {
        BrokerAccountService service = new BrokerAccountService(jdbc, tenantScopeService);
        when(tenantScopeService.currentCompanyScopeForUser(12L)).thenReturn(OptionalLong.empty());
        when(jdbc.query(anyString(), ArgumentMatchers.<RowMapper<BrokerAccountDto>>any(), eq(12L)))
                .thenReturn(List.of(account(3L, 12L, "ACTIVE")));

        service.getCurrentAccountForUser(12L);

        verify(jdbc).query(
                contains("WHERE u_bind.id = ? AND u_bind.enabled = 1 AND a.company_id = u_bind.company_id"),
                ArgumentMatchers.<RowMapper<BrokerAccountDto>>any(),
                eq(12L));
    }

    @Test
    void bindingWritesTheDedicatedOneToOneRelation() {
        BrokerAccountService service = new BrokerAccountService(jdbc, tenantScopeService);
        BrokerAccountDto account = account(91L, 42L, "ACTIVE");
        when(tenantScopeService.currentCompanyScope()).thenReturn(OptionalLong.empty());
        when(jdbc.query(anyString(), ArgumentMatchers.<RowMapper<BrokerAccountDto>>any(), eq(91L)))
                .thenReturn(List.of(account), List.of(account));
        when(jdbc.queryForList(contains("active_company_id"), eq(12L)))
                .thenReturn(List.of(Map.of("active_company_id", 42L)));
        when(jdbc.queryForObject(contains("a.company_id = u_target.company_id"),
                eq(Integer.class), eq(12L), eq(91L)))
                .thenReturn(1);
        when(jdbc.queryForList(contains("SELECT user_id FROM t_user_broker_account_binding"),
                eq(91L), eq(12L)))
                .thenReturn(List.of());
        when(jdbc.queryForList(contains("SELECT broker_account_id FROM t_user_broker_account_binding"),
                eq(12L)))
                .thenReturn(List.of());

        service.setCurrentAccountForUser(12L, 91L);

        verify(jdbc).update(contains("DELETE FROM t_user_broker_account_binding WHERE user_id = ?"), eq(12L));
        verify(jdbc).update(contains("INSERT INTO t_user_broker_account_binding (user_id, broker_account_id)"),
                eq(12L), eq(91L));
    }

    @Test
    void accountUnbindingClearsOnlyTheExpectedCurrentAccount() {
        BrokerAccountService service = new BrokerAccountService(jdbc, tenantScopeService);
        when(jdbc.queryForList(contains("SELECT id FROM users WHERE id = ?"), eq(12L)))
                .thenReturn(List.of(Map.of("id", 12L)));
        when(jdbc.queryForList(contains("SELECT broker_account_id FROM t_user_broker_account_binding"),
                eq(12L)))
                .thenReturn(List.of(Map.of("broker_account_id", 91L)));
        when(jdbc.update(contains("DELETE FROM t_user_broker_account_binding WHERE user_id = ?"),
                eq(12L), eq(91L)))
                .thenReturn(1);

        service.unbindCurrentAccountForUser(12L, 91L);

        verify(jdbc).update(contains("DELETE FROM t_user_broker_account_binding WHERE user_id = ? AND broker_account_id = ?"),
                eq(12L), eq(91L));
    }

    @Test
    void accountUnbindingIsIdempotentWhenUserIsAlreadyUnbound() {
        BrokerAccountService service = new BrokerAccountService(jdbc, tenantScopeService);
        when(jdbc.queryForList(contains("SELECT id FROM users WHERE id = ?"), eq(12L)))
                .thenReturn(List.of(Map.of("id", 12L)));
        when(jdbc.queryForList(contains("SELECT broker_account_id FROM t_user_broker_account_binding"),
                eq(12L)))
                .thenReturn(List.of());

        service.unbindCurrentAccountForUser(12L, 91L);

        verify(jdbc, org.mockito.Mockito.never()).update(anyString(), any(Object[].class));
    }

    @Test
    void accountUnbindingRejectsAStaleAccountSelection() {
        BrokerAccountService service = new BrokerAccountService(jdbc, tenantScopeService);
        when(jdbc.queryForList(contains("SELECT id FROM users WHERE id = ?"), eq(12L)))
                .thenReturn(List.of(Map.of("id", 12L)));
        when(jdbc.queryForList(contains("SELECT broker_account_id FROM t_user_broker_account_binding"),
                eq(12L)))
                .thenReturn(List.of(Map.of("broker_account_id", 92L)));

        assertThatThrownBy(() -> service.unbindCurrentAccountForUser(12L, 91L))
                .isInstanceOf(BusinessException.class)
                .hasMessageContaining("当前绑定已变化");

        verify(jdbc, org.mockito.Mockito.never()).update(anyString(), any(Object[].class));
    }

    @Test
    void accountUnbindingRequiresPlatformAdmin() {
        BrokerAccountService service = new BrokerAccountService(jdbc, tenantScopeService);
        doThrow(new AccessDeniedException("platform administrator required"))
                .when(tenantScopeService)
                .requirePlatformAdmin();

        assertThatThrownBy(() -> service.unbindCurrentAccountForUser(12L, 91L))
                .isInstanceOf(AccessDeniedException.class);

        verifyNoInteractions(jdbc);
    }

    @Test
    void bindingRejectsAnAccountInAnotherCompany() {
        BrokerAccountService service = new BrokerAccountService(jdbc, tenantScopeService);
        when(tenantScopeService.currentCompanyScope()).thenReturn(OptionalLong.empty());
        when(jdbc.queryForList(contains("active_company_id"), eq(12L)))
                .thenReturn(List.of(Map.of("active_company_id", 42L)));
        when(jdbc.query(anyString(), ArgumentMatchers.<RowMapper<BrokerAccountDto>>any(), eq(91L)))
                .thenReturn(List.of(account(91L, 3L, "ACTIVE")));
        when(jdbc.queryForObject(contains("a.company_id = u_target.company_id"),
                eq(Integer.class), eq(12L), eq(91L)))
                .thenReturn(0);

        assertThatThrownBy(() -> service.setCurrentAccountForUser(12L, 91L))
                .isInstanceOf(BusinessException.class);

        verify(jdbc, org.mockito.Mockito.never()).update(anyString(), any(Object[].class));
    }

    @Test
    void accountCreationRejectsInactiveCompany() {
        BrokerAccountService service = new BrokerAccountService(jdbc, tenantScopeService);
        BrokerAccountRequest request = new BrokerAccountRequest();
        request.setBrokerName("SCHWAB");
        request.setAccountNo("account-1");
        request.setCompanyId(42L);
        when(jdbc.queryForList(contains("FROM t_broker WHERE"),
                eq("schwab"), eq("schwab")))
                .thenReturn(List.of(Map.of("id", 3L)));
        when(jdbc.queryForList(contains("FROM t_company WHERE id = ? AND is_active = 1"), eq(42L)))
                .thenReturn(List.of());

        assertThatThrownBy(() -> service.createAccount(request))
                .isInstanceOf(BusinessException.class)
                .hasMessageContaining("不存在或未启用");

        verify(jdbc, org.mockito.Mockito.never()).update(anyString(), any(Object[].class));
    }

    @Test
    void accountCanBeCreatedWithoutUserAndRemainsUnbound() {
        BrokerAccountService service = new BrokerAccountService(jdbc, tenantScopeService);
        BrokerAccountRequest request = new BrokerAccountRequest();
        request.setBrokerName("SCHWAB");
        request.setAccountNo("account-2");
        request.setCompanyId(42L);
        request.setAccountType("CASH");
        request.setStatus("ACTIVE");
        when(jdbc.queryForList(contains("FROM t_broker WHERE"),
                eq("schwab"), eq("schwab")))
                .thenReturn(List.of(Map.of("id", 3L)));
        when(jdbc.queryForList(contains("FROM t_company WHERE id = ? AND is_active = 1"), eq(42L)))
                .thenReturn(List.of(Map.of("id", 42L)));
        when(jdbc.queryForObject(contains("WHERE broker_id = ? AND account_no = ?"),
                eq(Integer.class), eq(3L), eq("account-2")))
                .thenReturn(0);
        when(jdbc.update(contains("INSERT INTO t_broker_account"), any(Object[].class)))
                .thenReturn(1);
        when(jdbc.query(anyString(), ArgumentMatchers.<RowMapper<BrokerAccountDto>>any(),
                eq(3L), eq("account-2")))
                .thenReturn(List.of(account(92L, 42L, "ACTIVE")));

        service.createAccount(request);

        ArgumentCaptor<Object[]> insertArguments = ArgumentCaptor.forClass(Object[].class);
        verify(jdbc).update(contains("(company_id, broker_id, account_no"), insertArguments.capture());
        assertThat(insertArguments.getValue()[6]).isEqualTo("MOCK");
        verify(jdbc, org.mockito.Mockito.never())
                .update(contains("INSERT INTO t_user_broker_account_binding"), any(Object[].class));
    }

    @Test
    void etradeSandboxAccountStoresAccessTokenAndTokenSecretEncrypted() {
        BrokerAccountService service = new BrokerAccountService(
                jdbc,
                tenantScopeService,
                null,
                null,
                null,
                null,
                credentialStore,
                null);
        BrokerAccountRequest request = new BrokerAccountRequest();
        request.setBrokerName("ETRADE");
        request.setAccountNo("etrade-account-key");
        request.setCompanyId(42L);
        request.setAccountType("CASH");
        request.setStatus("ACTIVE");
        request.setApiEnvironment("SANDBOX");
        request.setEtradeAccessToken("sandbox-access-token");
        request.setEtradeTokenSecret("sandbox-token-secret");
        when(jdbc.queryForList(contains("FROM t_broker WHERE"),
                eq("etrade"), eq("etrade")))
                .thenReturn(List.of(Map.of("id", 8L)));
        when(jdbc.queryForList(contains("FROM t_company WHERE id = ? AND is_active = 1"), eq(42L)))
                .thenReturn(List.of(Map.of("id", 42L)));
        when(jdbc.queryForObject(contains("WHERE broker_id = ? AND account_no = ?"),
                eq(Integer.class), eq(8L), eq("etrade-account-key")))
                .thenReturn(0);
        when(jdbc.update(contains("INSERT INTO t_broker_account"), any(Object[].class)))
                .thenReturn(1);
        when(jdbc.query(anyString(), ArgumentMatchers.<RowMapper<BrokerAccountDto>>any(),
                eq(8L), eq("etrade-account-key")))
                .thenReturn(List.of(account(93L, 42L, "ACTIVE")));

        service.createAccount(request);

        verify(credentialStore).saveAccessToken(
                93L,
                "ETRADE",
                "SANDBOX",
                "ACCESS_TOKEN",
                "sandbox-access-token",
                "system");
        verify(credentialStore).saveAccessToken(
                93L,
                "ETRADE",
                "SANDBOX",
                "TOKEN_SECRET",
                "sandbox-token-secret",
                "system");
    }

    @Test
    void binanceStocksLiveAccountStoresApiKeyAndSecretEncrypted() {
        BrokerAccountService service = new BrokerAccountService(
                jdbc,
                tenantScopeService,
                null,
                null,
                null,
                null,
                credentialStore,
                null);
        BrokerAccountRequest request = new BrokerAccountRequest();
        request.setBrokerName("BINANCE_STOCKS");
        request.setAccountNo("binance-stocks-account");
        request.setCompanyId(42L);
        request.setAccountType("CASH");
        request.setStatus("ACTIVE");
        request.setApiEnvironment("LIVE");
        request.setBinanceStocksApiKey("api-key");
        request.setBinanceStocksSecretKey("secret-key");
        when(jdbc.queryForList(contains("FROM t_broker WHERE"),
                eq("binance_stocks"), eq("binance_stocks")))
                .thenReturn(List.of(Map.of("id", 9L)));
        when(jdbc.queryForList(contains("FROM t_company WHERE id = ? AND is_active = 1"), eq(42L)))
                .thenReturn(List.of(Map.of("id", 42L)));
        when(jdbc.queryForObject(contains("WHERE broker_id = ? AND account_no = ?"),
                eq(Integer.class), eq(9L), eq("binance-stocks-account")))
                .thenReturn(0);
        when(jdbc.update(contains("INSERT INTO t_broker_account"), any(Object[].class)))
                .thenReturn(1);
        when(jdbc.query(anyString(), ArgumentMatchers.<RowMapper<BrokerAccountDto>>any(),
                eq(9L), eq("binance-stocks-account")))
                .thenReturn(List.of(account(94L, 42L, "ACTIVE")));

        service.createAccount(request);

        verify(credentialStore).saveAccessToken(
                94L,
                "BINANCE_STOCKS",
                "LIVE",
                "API_KEY",
                "api-key",
                "system");
        verify(credentialStore).saveAccessToken(
                94L,
                "BINANCE_STOCKS",
                "LIVE",
                "API_SECRET",
                "secret-key",
                "system");
    }

    @Test
    void etradeSandboxAccountUpdatePreservesCredentialsWhenFieldsAreBlank() {
        BrokerAccountService service = new BrokerAccountService(
                jdbc,
                tenantScopeService,
                null,
                null,
                null,
                null,
                credentialStore,
                null);
        BrokerAccountDto existing = account(93L, 42L, "ACTIVE");
        existing.setBrokerId(8L);
        existing.setBrokerCode("ETRADE");
        existing.setBrokerName("E*TRADE");
        existing.setApiEnvironment("SANDBOX");
        existing.setAccountNo("etrade-account-key");
        BrokerAccountDto updated = account(93L, 42L, "ACTIVE");
        updated.setBrokerId(8L);
        updated.setBrokerCode("ETRADE");
        updated.setBrokerName("E*TRADE");
        updated.setApiEnvironment("SANDBOX");
        updated.setAccountNo("etrade-account-key");
        BrokerAccountRequest request = new BrokerAccountRequest();
        request.setBrokerName("ETRADE");
        request.setAccountNo("etrade-account-key");
        request.setCompanyId(42L);
        request.setAccountType("CASH");
        request.setStatus("ACTIVE");
        request.setApiEnvironment("SANDBOX");
        when(tenantScopeService.currentCompanyScope()).thenReturn(OptionalLong.empty());
        when(jdbc.query(anyString(), ArgumentMatchers.<RowMapper<BrokerAccountDto>>any(), eq(93L)))
                .thenReturn(List.of(existing), List.of(updated));
        when(jdbc.queryForList(contains("FROM t_broker WHERE"),
                eq("etrade"), eq("etrade")))
                .thenReturn(List.of(Map.of("id", 8L)));
        when(jdbc.update(contains("UPDATE t_broker_account SET account_type = ?"), any(Object[].class)))
                .thenReturn(1);

        service.updateAccount(93L, request);

        verify(credentialStore, org.mockito.Mockito.never()).saveAccessToken(
                any(), anyString(), anyString(), anyString(), anyString(), anyString());
    }

    @Test
    void accountUpdateRejectsChangingCompanyScope() {
        BrokerAccountService service = new BrokerAccountService(jdbc, tenantScopeService);
        BrokerAccountDto existing = account(91L, 42L, "ACTIVE");
        existing.setAccountNo("old-account");
        BrokerAccountRequest request = new BrokerAccountRequest();
        request.setBrokerName("SCHWAB");
        request.setAccountNo(BrokerAccountDto.maskAccountNo("old-account"));
        request.setAccountType("CASH");
        request.setStatus("ACTIVE");
        request.setApiEnvironment("MOCK");
        request.setCompanyId(43L);
        when(tenantScopeService.currentCompanyScope()).thenReturn(OptionalLong.empty());
        when(jdbc.query(anyString(), ArgumentMatchers.<RowMapper<BrokerAccountDto>>any(), eq(91L)))
                .thenReturn(List.of(existing));

        assertThatThrownBy(() -> service.updateAccount(91L, request))
                .isInstanceOf(BusinessException.class)
                .hasMessageContaining("所属公司创建后不可修改");

        verify(jdbc, org.mockito.Mockito.never()).update(anyString(), any(Object[].class));
    }

    @Test
    void accountCreationTranslatesConcurrentUniqueConflict() {
        BrokerAccountService service = new BrokerAccountService(jdbc, tenantScopeService);
        BrokerAccountRequest request = new BrokerAccountRequest();
        request.setBrokerName("SCHWAB");
        request.setAccountNo("account-2");
        request.setCompanyId(42L);
        request.setAccountType("CASH");
        request.setStatus("ACTIVE");
        request.setApiEnvironment("MOCK");
        when(jdbc.queryForList(contains("FROM t_broker WHERE"),
                eq("schwab"), eq("schwab")))
                .thenReturn(List.of(Map.of("id", 3L)));
        when(jdbc.queryForList(contains("FROM t_company WHERE id = ? AND is_active = 1"), eq(42L)))
                .thenReturn(List.of(Map.of("id", 42L)));
        when(jdbc.queryForObject(contains("WHERE broker_id = ? AND account_no = ?"),
                eq(Integer.class), eq(3L), eq("account-2")))
                .thenReturn(0);
        when(jdbc.update(contains("INSERT INTO t_broker_account"), any(Object[].class)))
                .thenThrow(new DuplicateKeyException("duplicate"));

        assertThatThrownBy(() -> service.createAccount(request))
                .isInstanceOf(BusinessException.class)
                .hasMessageContaining("券商账户号已存在");
    }

    @Test
    void companyAdminCannotMutateBrokerAccountsThroughService() {
        BrokerAccountService service = new BrokerAccountService(jdbc, tenantScopeService);
        doThrow(new AccessDeniedException("platform administrator required"))
                .when(tenantScopeService)
                .requirePlatformAdmin();

        assertThatThrownBy(() -> service.deleteAccount(91L))
                .isInstanceOf(AccessDeniedException.class);

        verifyNoInteractions(jdbc);
    }

    @Test
    void tastytradeAccountCreationRequiresAnExplicitEnvironment() {
        BrokerAccountService service = new BrokerAccountService(jdbc, tenantScopeService);
        BrokerAccountRequest request = new BrokerAccountRequest();
        request.setBrokerName("TASTYTRADE");
        request.setAccountNo("sandbox-account");

        assertThatThrownBy(() -> service.createAccount(request))
                .isInstanceOf(BusinessException.class)
                .hasMessageContaining("必须明确指定 API 环境");

        verifyNoInteractions(jdbc);
    }

    private BrokerAccountDto account(Long id, Long companyId, String status) {
        BrokerAccountDto account = new BrokerAccountDto();
        account.setId(id);
        account.setCompanyId(companyId);
        account.setBrokerId(3L);
        account.setBrokerCode("SCHWAB");
        account.setBrokerName("Schwab");
        account.setStatus(status);
        account.setApiEnvironment("MOCK");
        return account;
    }

    private BrokerAccountRequest updateRequest(
            BrokerAccountDto existing, String brokerName, String apiEnvironment) {
        BrokerAccountRequest request = new BrokerAccountRequest();
        request.setAccountNo(BrokerAccountDto.maskAccountNo(existing.getAccountNo()));
        request.setBrokerName(brokerName);
        request.setAccountType("CASH");
        request.setStatus("ACTIVE");
        request.setApiEnvironment(apiEnvironment);
        request.setCompanyId(existing.getCompanyId());
        return request;
    }
}
