package com.tradex.flashtrade.service;

import com.tradex.flashtrade.dto.admin.BrokerAccountDto;
import com.tradex.flashtrade.dto.admin.BrokerAccountRequest;
import com.tradex.flashtrade.exception.BusinessException;
import com.tradex.flashtrade.security.TenantScopeService;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentMatchers;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.RowMapper;
import org.springframework.security.access.AccessDeniedException;

import java.util.List;
import java.util.Map;
import java.util.OptionalLong;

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

    @Test
    void accountListIsFilteredByOwnerCompanyAndBindingIdentity() {
        BrokerAccountService service = new BrokerAccountService(jdbc, tenantScopeService);
        when(tenantScopeService.currentCompanyScope()).thenReturn(OptionalLong.of(42L));
        when(jdbc.query(anyString(), ArgumentMatchers.<RowMapper<BrokerAccountDto>>any(), eq(42L)))
                .thenReturn(List.of());

        service.listAccounts();

        verify(jdbc).query(
                contains("WHERE u.company_id = ?"),
                ArgumentMatchers.<RowMapper<BrokerAccountDto>>any(),
                eq(42L));
        verify(jdbc).query(
                contains("u_bind.company_id = u.company_id"),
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
                contains("WHERE a.id = ? AND u.company_id = ?"),
                ArgumentMatchers.<RowMapper<BrokerAccountDto>>any(),
                eq(91L),
                eq(42L));
    }

    @Test
    void currentAccountLookupUsesBindingAndOwnerCompanyScopes() {
        BrokerAccountService service = new BrokerAccountService(jdbc, tenantScopeService);
        when(tenantScopeService.currentCompanyScopeForUser(12L)).thenReturn(OptionalLong.of(42L));
        when(jdbc.query(anyString(), ArgumentMatchers.<RowMapper<BrokerAccountDto>>any(), eq(12L), eq(42L)))
                .thenReturn(List.of());

        assertThatThrownBy(() -> service.getCurrentAccountForUser(12L))
                .isInstanceOf(BusinessException.class);

        verify(jdbc).query(
                contains("WHERE u_bind.id = ? AND u_owner.company_id = u_bind.company_id " +
                        "AND u_bind.company_id = ?"),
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
                contains("WHERE u_bind.id = ? AND u_owner.company_id = u_bind.company_id"),
                ArgumentMatchers.<RowMapper<BrokerAccountDto>>any(),
                eq(12L));
    }

    @Test
    void bindingRejectsAnAccountOwnedByAnotherCompany() {
        BrokerAccountService service = new BrokerAccountService(jdbc, tenantScopeService);
        when(tenantScopeService.currentCompanyScope()).thenReturn(OptionalLong.empty());
        when(jdbc.queryForList(contains("active_company_id"), eq(12L)))
                .thenReturn(List.of(Map.of("active_company_id", 42L)));
        when(jdbc.query(anyString(), ArgumentMatchers.<RowMapper<BrokerAccountDto>>any(), eq(91L)))
                .thenReturn(List.of(account(91L, 3L, "ACTIVE")));
        when(jdbc.queryForObject(contains("u_owner.company_id"), eq(Integer.class), eq(12L), eq(91L)))
                .thenReturn(0);

        assertThatThrownBy(() -> service.setCurrentAccountForUser(12L, 91L))
                .isInstanceOf(BusinessException.class);

        verify(jdbc, org.mockito.Mockito.never()).update(anyString(), any(Object[].class));
    }

    @Test
    void accountCreationRejectsUserWithoutActiveCompany() {
        BrokerAccountService service = new BrokerAccountService(jdbc, tenantScopeService);
        BrokerAccountRequest request = new BrokerAccountRequest();
        request.setBrokerName("SCHWAB");
        request.setAccountNo("account-1");
        request.setUserId(12L);
        when(jdbc.queryForList(contains("FROM t_broker WHERE"),
                eq("schwab"), eq("schwab")))
                .thenReturn(List.of(Map.of("id", 3L)));
        when(jdbc.queryForList(contains("active_company_id"), eq(12L)))
                .thenReturn(List.of(java.util.Collections.singletonMap("active_company_id", null)));

        assertThatThrownBy(() -> service.createAccount(request))
                .isInstanceOf(BusinessException.class)
                .hasMessageContaining("未归属有效启用公司");

        verify(jdbc, org.mockito.Mockito.never()).update(anyString(), any(Object[].class));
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

    private BrokerAccountDto account(Long id, Long userId, String status) {
        BrokerAccountDto account = new BrokerAccountDto();
        account.setId(id);
        account.setUserId(userId);
        account.setStatus(status);
        return account;
    }
}
