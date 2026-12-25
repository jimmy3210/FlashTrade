package com.tradex.flashtrade.service;

import com.tradex.flashtrade.dto.admin.UserAdminDto;
import com.tradex.flashtrade.dto.admin.UserCreateRequest;
import com.tradex.flashtrade.audit.AuditLogger;
import com.tradex.flashtrade.exception.BusinessException;
import com.tradex.flashtrade.exception.ErrorCode;
import com.tradex.flashtrade.security.TenantScopeService;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.ArgumentMatchers;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.PreparedStatementCreator;
import org.springframework.jdbc.core.RowMapper;
import org.springframework.jdbc.support.GeneratedKeyHolder;
import org.springframework.jdbc.support.KeyHolder;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.crypto.password.PasswordEncoder;

import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.Statement;
import java.math.BigDecimal;
import java.util.List;
import java.util.Map;
import java.util.OptionalLong;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

@ExtendWith(MockitoExtension.class)
class AdminUserServiceTest {

    @Mock
    private JdbcTemplate jdbc;

    @Mock
    private PasswordEncoder passwordEncoder;

    @Mock
    private TenantScopeService tenantScopeService;

    @Mock
    private AuditLogger auditLogger;

    @AfterEach
    void clearSecurityContext() {
        SecurityContextHolder.clearContext();
    }

    @Test
    void updateUserPreservesRoleAndDoesNotBindBrokerAccount() throws Exception {
        AdminUserService service = new AdminUserService(jdbc, passwordEncoder, tenantScopeService, auditLogger);
        when(tenantScopeService.currentCompanyScope()).thenReturn(OptionalLong.empty());
        when(jdbc.queryForObject(contains("FROM t_company"), eq(Integer.class), eq(7L))).thenReturn(1);
        when(jdbc.queryForObject(
                contains("FROM t_user_broker_account_binding WHERE user_id = ?"),
                eq(Integer.class),
                eq(12L))).thenReturn(0);
        ResultSet resultSet = mock(ResultSet.class);
        when(resultSet.getLong("user_id")).thenReturn(12L);
        when(resultSet.getString("login_id")).thenReturn("operator");
        when(resultSet.getString("username")).thenReturn("operator");
        when(resultSet.getString("role")).thenReturn("ROLE_ADMIN");
        when(resultSet.getBoolean("enabled")).thenReturn(true);
        when(resultSet.getString("account_user_id")).thenReturn("account-1");
        when(resultSet.getString("broker_name")).thenReturn("SCHWAB");
        when(resultSet.getObject("company_id")).thenReturn(5L, 7L);
        when(resultSet.getString("company_name")).thenReturn("Old Company", "New Company");
        when(jdbc.query(anyString(), ArgumentMatchers.<RowMapper<UserAdminDto>>any(), eq(12L)))
                .thenAnswer(invocation -> {
                    RowMapper<UserAdminDto> mapper = invocation.getArgument(1);
                    return List.of(mapper.mapRow(resultSet, 0));
                });
        UserCreateRequest request = new UserCreateRequest();
        request.setUserId("operator");
        request.setUsername("operator-updated");
        request.setCompanyId(7L);
        request.setPlatformFeePer10000Shares(new BigDecimal("25"));

        SecurityContextHolder.getContext().setAuthentication(
                new UsernamePasswordAuthenticationToken(
                        "platform-admin",
                        "credentials-not-used",
                        List.of(new SimpleGrantedAuthority("ROLE_SUPER_ADMIN"))));

        service.updateUser(12L, request);

        ArgumentCaptor<Object[]> arguments = ArgumentCaptor.forClass(Object[].class);
        verify(jdbc).update(contains("UPDATE users SET user_name"), arguments.capture());
        assertThat(arguments.getValue()).containsExactly(
                "operator-updated", 7L, "ROLE_ADMIN", true,
                250000L, 12L);
        verify(jdbc, never()).queryForList(contains("FROM t_broker"), any(Object[].class));
        verify(passwordEncoder, never()).encode(anyString());
        verify(auditLogger).logOperation(
                isNull(),
                eq("platform-admin"),
                eq("ASSIGN_USER_COMPANY"),
                eq("USER"),
                eq(12L),
                eq("operator"),
                eq(5L),
                eq(7L),
                eq("更新用户公司 Scope"),
                isNull(),
                eq("/users/12"),
                eq("PUT"),
                eq(200),
                isNull());
        verify(auditLogger).logOperation(
                isNull(),
                eq("platform-admin"),
                eq("UPDATE_USER_PLATFORM_FEE"),
                eq("USER"),
                eq(12L),
                eq("operator"),
                isNull(),
                eq(new BigDecimal("25")),
                eq("更新用户专属平台手续费"),
                isNull(),
                eq("/users/12"),
                eq("PUT"),
                eq(200),
                isNull());
    }

    @Test
    void updateUserCannotChangeCompanyWhileAccountIsBound() throws Exception {
        AdminUserService service = new AdminUserService(jdbc, passwordEncoder, tenantScopeService, auditLogger);
        when(tenantScopeService.currentCompanyScope()).thenReturn(OptionalLong.empty());
        when(jdbc.queryForObject(contains("FROM t_company"), eq(Integer.class), eq(7L))).thenReturn(1);
        when(jdbc.queryForObject(
                contains("FROM t_user_broker_account_binding WHERE user_id = ?"),
                eq(Integer.class),
                eq(12L))).thenReturn(1);
        ResultSet resultSet = mock(ResultSet.class);
        when(resultSet.getLong("user_id")).thenReturn(12L);
        when(resultSet.getString("login_id")).thenReturn("operator");
        when(resultSet.getString("username")).thenReturn("operator");
        when(resultSet.getString("role")).thenReturn("ROLE_TRADER");
        when(resultSet.getBoolean("enabled")).thenReturn(true);
        when(resultSet.getString("account_user_id")).thenReturn("••••1234");
        when(resultSet.getString("broker_name")).thenReturn("SCHWAB");
        when(resultSet.getObject("company_id")).thenReturn(5L);
        when(resultSet.getString("company_name")).thenReturn("Old Company");
        when(jdbc.query(anyString(), ArgumentMatchers.<RowMapper<UserAdminDto>>any(), eq(12L)))
                .thenAnswer(invocation -> {
                    RowMapper<UserAdminDto> mapper = invocation.getArgument(1);
                    return List.of(mapper.mapRow(resultSet, 0));
                });
        UserCreateRequest request = new UserCreateRequest();
        request.setUserId("operator");
        request.setUsername("operator");
        request.setCompanyId(7L);

        assertThatThrownBy(() -> service.updateUser(12L, request))
                .isInstanceOf(BusinessException.class)
                .hasMessageContaining("解除绑定");

        verify(jdbc, never()).update(contains("UPDATE users SET user_name"), any(Object[].class));
        verifyNoInteractions(passwordEncoder, auditLogger);
    }

    @Test
    void updateWithoutFeeFieldPreservesExistingUserRate() {
        AdminUserService service = new AdminUserService(jdbc, passwordEncoder, tenantScopeService, auditLogger);
        when(tenantScopeService.currentCompanyScope()).thenReturn(OptionalLong.empty());
        when(jdbc.queryForObject(contains("FROM t_company"), eq(Integer.class), eq(7L))).thenReturn(1);
        UserAdminDto existing = new UserAdminDto();
        existing.setUserId(12L);
        existing.setLoginId("operator");
        existing.setUsername("operator");
        existing.setRole("ROLE_TRADER");
        existing.setDeleteFlag(0);
        existing.setCompanyId(7L);
        existing.setPlatformFeePer10000Shares(new BigDecimal("10.0000"));
        when(jdbc.query(anyString(), ArgumentMatchers.<RowMapper<UserAdminDto>>any(), eq(12L)))
                .thenReturn(List.of(existing));
        UserCreateRequest request = new UserCreateRequest();
        request.setUserId("operator");
        request.setUsername("operator-updated");
        request.setCompanyId(7L);

        service.updateUser(12L, request);

        ArgumentCaptor<Object[]> arguments = ArgumentCaptor.forClass(Object[].class);
        verify(jdbc).update(contains("UPDATE users SET user_name"), arguments.capture());
        assertThat(arguments.getValue()).containsExactly(
                "operator-updated", 7L, "ROLE_TRADER", true, 100000L, 12L);
        verify(auditLogger, never()).logOperation(
                any(), any(), eq("UPDATE_USER_PLATFORM_FEE"), any(), any(), any(),
                any(), any(), any(), any(), any(), any(), any(), any());
    }

    @Test
    void explicitNullFeeClearsTheUserOverride() {
        AdminUserService service = new AdminUserService(jdbc, passwordEncoder, tenantScopeService, auditLogger);
        when(tenantScopeService.currentCompanyScope()).thenReturn(OptionalLong.empty());
        when(jdbc.queryForObject(contains("FROM t_company"), eq(Integer.class), eq(7L))).thenReturn(1);
        UserAdminDto existing = new UserAdminDto();
        existing.setUserId(12L);
        existing.setLoginId("operator");
        existing.setUsername("operator");
        existing.setRole("ROLE_TRADER");
        existing.setDeleteFlag(0);
        existing.setCompanyId(7L);
        existing.setPlatformFeePer10000Shares(new BigDecimal("10.0000"));
        when(jdbc.query(anyString(), ArgumentMatchers.<RowMapper<UserAdminDto>>any(), eq(12L)))
                .thenReturn(List.of(existing));
        UserCreateRequest request = new UserCreateRequest();
        request.setUserId("operator");
        request.setUsername("operator");
        request.setCompanyId(7L);
        request.setPlatformFeePer10000Shares(null);

        service.updateUser(12L, request);

        ArgumentCaptor<Object[]> arguments = ArgumentCaptor.forClass(Object[].class);
        verify(jdbc).update(contains("UPDATE users SET user_name"), arguments.capture());
        assertThat(arguments.getValue()[4]).isNull();
    }

    @Test
    void listUsersFiltersRowsToCurrentCompany() {
        AdminUserService service = new AdminUserService(jdbc, passwordEncoder, tenantScopeService, auditLogger);
        when(tenantScopeService.currentCompanyScope()).thenReturn(OptionalLong.of(42L));
        when(jdbc.query(anyString(), ArgumentMatchers.<RowMapper<UserAdminDto>>any(), any(Object[].class)))
                .thenReturn(List.of());

        assertThat(service.listUsers()).isEmpty();

        verify(jdbc).query(
                contains("WHERE u.company_id = ?"),
                ArgumentMatchers.<RowMapper<UserAdminDto>>any(),
                eq(new Object[]{42L}));
    }

    @Test
    void userListUsesCurrentBindingAndMasksAccountNumber() throws Exception {
        AdminUserService service = new AdminUserService(jdbc, passwordEncoder, tenantScopeService, auditLogger);
        when(tenantScopeService.currentCompanyScope()).thenReturn(OptionalLong.empty());
        ResultSet resultSet = mock(ResultSet.class);
        when(resultSet.getLong("user_id")).thenReturn(12L);
        when(resultSet.getString("login_id")).thenReturn("trader-login");
        when(resultSet.getString("username")).thenReturn("trader");
        when(resultSet.getString("role")).thenReturn("ROLE_TRADER");
        when(resultSet.getBoolean("enabled")).thenReturn(true);
        when(resultSet.getString("account_user_id")).thenReturn("123456789");
        when(resultSet.getString("broker_name")).thenReturn("TASTYTRADE");
        when(resultSet.getObject("company_id")).thenReturn(42L);
        when(resultSet.getString("company_name")).thenReturn("Company");
        String[] query = new String[1];
        when(jdbc.query(anyString(), ArgumentMatchers.<RowMapper<UserAdminDto>>any()))
                .thenAnswer(invocation -> {
                    query[0] = invocation.getArgument(0);
                    RowMapper<UserAdminDto> mapper = invocation.getArgument(1);
                    return List.of(mapper.mapRow(resultSet, 0));
                });

        List<UserAdminDto> users = service.listUsers();

        assertThat(query[0])
                .contains("u.user_name AS username")
                .doesNotContain("u.username")
                .contains("binding.user_id = u.id")
                .contains("a.id = binding.broker_account_id")
                .doesNotContain("WHERE user_id = u.id AND status = 'ACTIVE'");
        assertThat(users).singleElement()
                .extracting(UserAdminDto::getAccountUserId)
                .isEqualTo("•••••6789");
    }

    @Test
    void getUserHidesUsersOutsideCurrentCompany() {
        AdminUserService service = new AdminUserService(jdbc, passwordEncoder, tenantScopeService, auditLogger);
        when(tenantScopeService.currentCompanyScope()).thenReturn(OptionalLong.of(42L));
        when(jdbc.query(anyString(), ArgumentMatchers.<RowMapper<UserAdminDto>>any(), eq(12L), eq(42L)))
                .thenReturn(List.of());

        assertThatThrownBy(() -> service.getUser(12L))
                .isInstanceOf(BusinessException.class);

        verify(jdbc).query(
                contains("WHERE u.id = ? AND u.company_id = ?"),
                ArgumentMatchers.<RowMapper<UserAdminDto>>any(),
                eq(12L),
                eq(42L));
    }

    @Test
    void companyAdminCannotUseUserMutationService() {
        AdminUserService service = new AdminUserService(jdbc, passwordEncoder, tenantScopeService, auditLogger);
        doThrow(new AccessDeniedException("platform administrator required"))
                .when(tenantScopeService)
                .requirePlatformAdmin();

        assertThatThrownBy(() -> service.changePassword(12L, "new-password"))
                .isInstanceOf(AccessDeniedException.class);

        verifyNoInteractions(jdbc, passwordEncoder);
    }

    @Test
    void adminPasswordResetInvalidatesExistingTraderSessions() {
        AdminUserService service = new AdminUserService(jdbc, passwordEncoder, tenantScopeService, auditLogger);
        when(tenantScopeService.currentCompanyScope()).thenReturn(OptionalLong.empty());
        UserAdminDto target = new UserAdminDto();
        target.setUserId(12L);
        target.setLoginId("trader-login");
        target.setUsername("Trader Name");
        when(jdbc.query(anyString(), ArgumentMatchers.<RowMapper<UserAdminDto>>any(), eq(12L)))
                .thenReturn(List.of(target));
        when(passwordEncoder.encode("new-password")).thenReturn("hashed-password");

        service.changePassword(12L, "new-password");

        verify(jdbc).update(
                contains("auth_version = auth_version + 1"),
                eq("hashed-password"),
                eq(12L));
    }

    @Test
    void adminPasswordResetRejectsPasswordContainingTargetIdentity() {
        AdminUserService service = new AdminUserService(jdbc, passwordEncoder, tenantScopeService, auditLogger);
        when(tenantScopeService.currentCompanyScope()).thenReturn(OptionalLong.empty());
        UserAdminDto target = new UserAdminDto();
        target.setUserId(12L);
        target.setLoginId("trader-login");
        target.setUsername("Trader Name");
        when(jdbc.query(anyString(), ArgumentMatchers.<RowMapper<UserAdminDto>>any(), eq(12L)))
                .thenReturn(List.of(target));

        assertThatThrownBy(() ->
                service.changePassword(12L, "Strong-TRADER-LOGIN-91!"))
                .isInstanceOf(BusinessException.class)
                .satisfies(error -> assertThat(((BusinessException) error).getErrorCode())
                        .isEqualTo(ErrorCode.PASSWORD_CONTAINS_IDENTITY));

        verify(passwordEncoder, never()).encode(anyString());
        verify(jdbc, never()).update(contains("auth_version = auth_version + 1"),
                anyString(), anyLong());
    }

    @Test
    void createUserRejectsPasswordContainingLoginId() {
        AdminUserService service = new AdminUserService(jdbc, passwordEncoder, tenantScopeService, auditLogger);
        when(jdbc.queryForObject(contains("FROM t_company"), eq(Integer.class), eq(7L))).thenReturn(1);
        when(jdbc.queryForObject(
                contains("FROM users WHERE user_id"), eq(Integer.class), eq("new-user"))).thenReturn(0);
        UserCreateRequest request = new UserCreateRequest();
        request.setUserId("new-user");
        request.setUsername("Friendly Trader");
        request.setPassword("Strong-New-User-Password1!");
        request.setCompanyId(7L);

        assertThatThrownBy(() -> service.createUser(request))
                .isInstanceOf(BusinessException.class)
                .satisfies(error -> assertThat(((BusinessException) error).getErrorCode())
                        .isEqualTo(ErrorCode.PASSWORD_CONTAINS_IDENTITY));

        verify(passwordEncoder, never()).encode(anyString());
        verify(jdbc, never()).update(any(PreparedStatementCreator.class), any(KeyHolder.class));
    }

    @Test
    void updateUserRejectsPasswordContainingUsername() {
        AdminUserService service = new AdminUserService(jdbc, passwordEncoder, tenantScopeService, auditLogger);
        when(tenantScopeService.currentCompanyScope()).thenReturn(OptionalLong.empty());
        when(jdbc.queryForObject(contains("FROM t_company"), eq(Integer.class), eq(7L))).thenReturn(1);
        UserAdminDto existing = new UserAdminDto();
        existing.setUserId(12L);
        existing.setLoginId("trader-login");
        existing.setUsername("Trader Name");
        existing.setRole("ROLE_TRADER");
        existing.setDeleteFlag(0);
        existing.setCompanyId(7L);
        when(jdbc.query(anyString(), ArgumentMatchers.<RowMapper<UserAdminDto>>any(), eq(12L)))
                .thenReturn(List.of(existing));
        UserCreateRequest request = new UserCreateRequest();
        request.setUserId("trader-login");
        request.setUsername("Friendly Trader");
        request.setPassword("Strong-Friendly Trader-91!");
        request.setCompanyId(7L);

        assertThatThrownBy(() -> service.updateUser(12L, request))
                .isInstanceOf(BusinessException.class)
                .satisfies(error -> assertThat(((BusinessException) error).getErrorCode())
                        .isEqualTo(ErrorCode.PASSWORD_CONTAINS_IDENTITY));

        verify(passwordEncoder, never()).encode(anyString());
        verify(jdbc, never()).update(contains("UPDATE users SET user_name"), any(Object[].class));
    }

    @Test
    void createUserRejectsInactiveCompanyBeforeWriting() {
        AdminUserService service = new AdminUserService(jdbc, passwordEncoder, tenantScopeService, auditLogger);
        when(jdbc.queryForObject(contains("FROM t_company"), eq(Integer.class), eq(9L))).thenReturn(0);
        UserCreateRequest request = new UserCreateRequest();
        request.setUserId("new-user");
        request.setUsername("new-user");
        request.setPassword("valid-password");
        request.setCompanyId(9L);

        assertThatThrownBy(() -> service.createUser(request))
                .isInstanceOf(BusinessException.class);

        verifyNoInteractions(passwordEncoder, auditLogger);
        verify(jdbc, never()).update(any(PreparedStatementCreator.class), any(KeyHolder.class));
    }

    @Test
    void createUserWithoutBrokerFieldsDoesNotCreateBinding() throws Exception {
        AdminUserService service = new AdminUserService(jdbc, passwordEncoder, tenantScopeService, auditLogger);
        when(tenantScopeService.currentCompanyScope()).thenReturn(OptionalLong.empty());
        when(jdbc.queryForObject(contains("FROM t_company"), eq(Integer.class), eq(7L))).thenReturn(1);
        when(jdbc.queryForObject(contains("FROM users WHERE user_id"), eq(Integer.class), eq("new-user")))
                .thenReturn(0);
        when(passwordEncoder.encode("valid-password")).thenReturn("hashed-password");
        doAnswer(invocation -> {
            GeneratedKeyHolder keyHolder = invocation.getArgument(1);
            keyHolder.getKeyList().add(Map.of("GENERATED_KEY", 13L));
            return 1;
        }).when(jdbc).update(any(PreparedStatementCreator.class), any(KeyHolder.class));
        ResultSet resultSet = mock(ResultSet.class);
        when(resultSet.getLong("user_id")).thenReturn(13L);
        when(resultSet.getString("login_id")).thenReturn("new-user");
        when(resultSet.getString("username")).thenReturn("new-user");
        when(resultSet.getString("role")).thenReturn("ROLE_TRADER");
        when(resultSet.getBoolean("enabled")).thenReturn(true);
        when(resultSet.getString("account_user_id")).thenReturn(null);
        when(resultSet.getString("broker_name")).thenReturn(null);
        when(resultSet.getObject("company_id")).thenReturn(7L);
        when(resultSet.getString("company_name")).thenReturn("Company");
        when(jdbc.query(anyString(), ArgumentMatchers.<RowMapper<UserAdminDto>>any(), eq(13L)))
                .thenAnswer(invocation -> {
                    RowMapper<UserAdminDto> mapper = invocation.getArgument(1);
                    return List.of(mapper.mapRow(resultSet, 0));
                });

        UserCreateRequest request = new UserCreateRequest();
        request.setUserId("new-user");
        request.setUsername("new-user");
        request.setPassword("valid-password");
        request.setCompanyId(7L);

        UserAdminDto created = service.createUser(request);

        assertThat(created.getAccountUserId()).isNull();
        assertThat(created.getBrokerName()).isNull();
        ArgumentCaptor<PreparedStatementCreator> statementCreator =
                ArgumentCaptor.forClass(PreparedStatementCreator.class);
        verify(jdbc).update(statementCreator.capture(), any(KeyHolder.class));
        Connection connection = mock(Connection.class);
        when(connection.prepareStatement(anyString(), eq(Statement.RETURN_GENERATED_KEYS)))
                .thenReturn(mock(PreparedStatement.class));
        statementCreator.getValue().createPreparedStatement(connection);
        ArgumentCaptor<String> insertSql = ArgumentCaptor.forClass(String.class);
        verify(connection).prepareStatement(insertSql.capture(), eq(Statement.RETURN_GENERATED_KEYS));
        assertThat(insertSql.getValue())
                .contains("(user_id, user_name, password_hash")
                .doesNotContain("(user_id, username,");
        verify(jdbc, never()).queryForList(anyString(), any(Object[].class));
        verify(auditLogger).logOperation(
                isNull(),
                isNull(),
                eq("CREATE_USER_WITH_COMPANY"),
                eq("USER"),
                eq(13L),
                eq("new-user"),
                isNull(),
                eq(7L),
                eq("创建用户并分配公司 Scope"),
                isNull(),
                eq("/users"),
                eq("POST"),
                eq(201),
                isNull());
    }

    @Test
    void createUserRejectsBrokerBindingFieldsBeforeWriting() {
        AdminUserService service = new AdminUserService(jdbc, passwordEncoder, tenantScopeService, auditLogger);
        UserCreateRequest request = new UserCreateRequest();
        request.setUserId("new-user");
        request.setUsername("new-user");
        request.setAccountUserId("account-9");
        request.setBrokerName("SCHWAB");

        assertThatThrownBy(() -> service.createUser(request))
                .isInstanceOf(BusinessException.class)
                .hasMessageContaining("请使用券商账户管理接口");

        verifyNoInteractions(jdbc, passwordEncoder, auditLogger);
    }

    @Test
    void updateUserRejectsBrokerBindingFieldsBeforeWriting() {
        AdminUserService service = new AdminUserService(jdbc, passwordEncoder, tenantScopeService, auditLogger);
        UserCreateRequest request = new UserCreateRequest();
        request.setUserId("new-user");
        request.setUsername("new-user");
        request.setAccountUserId("account-9");
        request.setBrokerName("SCHWAB");

        assertThatThrownBy(() -> service.updateUser(12L, request))
                .isInstanceOf(BusinessException.class)
                .hasMessageContaining("请使用券商账户管理接口");

        verifyNoInteractions(jdbc, passwordEncoder, auditLogger);
    }

    @Test
    void createUserRejectsMissingCompany() {
        AdminUserService service = new AdminUserService(jdbc, passwordEncoder, tenantScopeService, auditLogger);

        assertThatThrownBy(() -> service.createUser(new UserCreateRequest()))
                .isInstanceOf(BusinessException.class);

        verifyNoInteractions(jdbc, passwordEncoder, auditLogger);
    }
}
