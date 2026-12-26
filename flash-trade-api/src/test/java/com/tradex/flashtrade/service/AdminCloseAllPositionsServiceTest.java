package com.tradex.flashtrade.service;

import com.tradex.flashtrade.dto.admin.BrokerAccountDto;
import com.tradex.flashtrade.dto.trade.CloseAllPositionsExecutionResponse;
import com.tradex.flashtrade.dto.trade.CloseAllPositionsPreviewResponse;
import com.tradex.flashtrade.config.BrokerMode;
import com.tradex.flashtrade.entity.User;
import com.tradex.flashtrade.exception.BusinessException;
import com.tradex.flashtrade.exception.ErrorCode;
import com.tradex.flashtrade.repository.OperationLogRepository;
import com.tradex.flashtrade.repository.UserRepository;
import com.tradex.flashtrade.security.AuthService;
import com.tradex.flashtrade.security.TenantScopeService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.dao.DataAccessResourceFailureException;
import org.springframework.security.access.AccessDeniedException;

import java.util.List;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;

@ExtendWith(MockitoExtension.class)
class AdminCloseAllPositionsServiceTest {

    private static final Long TARGET_USER_ID = 23L;
    private static final Long COMPANY_ID = 42L;
    private static final Long BROKER_ACCOUNT_ID = 71L;
    private static final String OPERATION_ID = "a1b2c3d4e5f6478899aabbccddeeff00";
    private static final String FINGERPRINT = "0123456789abcdef0123456789abcdef"
            + "0123456789abcdef0123456789abcdef";

    @Mock private UserRepository userRepository;
    @Mock private BrokerAccountService brokerAccountService;
    @Mock private TradeExecutionService tradeExecutionService;
    @Mock private TenantScopeService tenantScopeService;
    @Mock private BrokerConfigService brokerConfigService;
    @Mock private OperationLogRepository operationLogRepository;
    @Mock private AuthService authService;

    private AdminCloseAllPositionsService service;
    private User targetUser;
    private BrokerAccountDto account;

    @BeforeEach
    void setUp() {
        service = new AdminCloseAllPositionsService(
                userRepository,
                brokerAccountService,
                tradeExecutionService,
                tenantScopeService,
                brokerConfigService,
                operationLogRepository,
                authService);
        targetUser = new User();
        targetUser.setId(TARGET_USER_ID);
        targetUser.setUserId("trader-23");
        targetUser.setUsername("trader-23");
        targetUser.setCompanyId(COMPANY_ID);
        targetUser.setEnabled(true);
        account = new BrokerAccountDto();
        account.setId(BROKER_ACCOUNT_ID);
        account.setCompanyId(COMPANY_ID);
        account.setAccountNo("sandbox-account-1234");
        account.setBrokerCode("TASTYTRADE");
        account.setBrokerName("Tastytrade");
        account.setCurrentBindingUserId(TARGET_USER_ID);
        account.setApiEnvironment("MOCK");

        lenient().when(userRepository.findById(TARGET_USER_ID)).thenReturn(Optional.of(targetUser));
        lenient().when(brokerAccountService.getCurrentAccountForUser(TARGET_USER_ID)).thenReturn(account);
        lenient().when(authService.getCurrentUserId()).thenReturn(7L);
        lenient().when(authService.getCurrentUsername()).thenReturn("risk-admin");
        lenient().when(operationLogRepository.saveAndFlush(any()))
                .thenAnswer(invocation -> invocation.getArgument(0));
    }

    @Test
    void previewUsesTargetUsersCurrentlyBoundAccountAndAuditsTheOperator() {
        CloseAllPositionsPreviewResponse preview = new CloseAllPositionsPreviewResponse(
                OPERATION_ID, FINGERPRINT, "b".repeat(64), List.of(), List.of());
        when(tradeExecutionService.previewCloseAllPositions(
                "trader-23", BROKER_ACCOUNT_ID, OPERATION_ID)).thenReturn(preview);

        var result = service.preview(TARGET_USER_ID, OPERATION_ID, "127.0.0.1", "test-agent");

        assertThat(result.userId()).isEqualTo(TARGET_USER_ID);
        assertThat(result.brokerAccountId()).isEqualTo(BROKER_ACCOUNT_ID);
        assertThat(result.apiEnvironment()).isEqualTo("MOCK");
        assertThat(result.maskedAccountNo()).isEqualTo(BrokerAccountDto.maskAccountNo("sandbox-account-1234"));
        verify(tenantScopeService).assertCompanyAccess(COMPANY_ID);
        verify(tradeExecutionService).previewCloseAllPositions(
                "trader-23", BROKER_ACCOUNT_ID, OPERATION_ID);
        verify(operationLogRepository).saveAndFlush(argThat(log ->
                "ADMIN_CLOSE_ALL_PREVIEW".equals(log.getOperation())
                        && TARGET_USER_ID.equals(log.getTargetId())
                        && "risk-admin".equals(log.getOperatorUsername())
                        && "ADMIN".equals(log.getIdentityType())));
    }

    @Test
    void executeRequiresPreviewFingerprintAndWritesStartAndResultAudit() {
        when(tradeExecutionService.executeCloseAllPositions(
                "trader-23", BROKER_ACCOUNT_ID, OPERATION_ID, FINGERPRINT))
                .thenReturn(new CloseAllPositionsExecutionResponse(OPERATION_ID, true, List.of()));

        var result = service.execute(
                TARGET_USER_ID, OPERATION_ID, FINGERPRINT, "127.0.0.1", "test-agent");

        assertThat(result.execution().allAccepted()).isTrue();
        verify(tradeExecutionService).executeCloseAllPositions(
                "trader-23", BROKER_ACCOUNT_ID, OPERATION_ID, FINGERPRINT);
        verify(operationLogRepository, times(2)).saveAndFlush(any());
    }

    @Test
    void liveAccountIsRejectedBeforeBrokerPreviewOrExecution() {
        account.setApiEnvironment("LIVE");

        assertThatThrownBy(() -> service.preview(TARGET_USER_ID, OPERATION_ID, "127.0.0.1", "test-agent"))
                .isInstanceOf(BusinessException.class)
                .extracting(exception -> ((BusinessException) exception).getErrorCode())
                .isEqualTo(ErrorCode.ACCESS_DENIED);

        assertThatThrownBy(() -> service.execute(
                TARGET_USER_ID, OPERATION_ID, FINGERPRINT, "127.0.0.1", "test-agent"))
                .isInstanceOf(BusinessException.class)
                .extracting(exception -> ((BusinessException) exception).getErrorCode())
                .isEqualTo(ErrorCode.ACCESS_DENIED);
        verifyNoInteractions(tradeExecutionService, operationLogRepository);
    }

    @Test
    void nonTastytradePreviewRequiresMockAccountAndMockRuntimeMode() {
        account.setBrokerCode("SCHWAB");
        account.setBrokerName("Schwab");
        account.setApiEnvironment("MOCK");
        when(brokerConfigService.getEffectiveMode("SCHWAB")).thenReturn(BrokerMode.MOCK);
        CloseAllPositionsPreviewResponse preview = new CloseAllPositionsPreviewResponse(
                OPERATION_ID, FINGERPRINT, "b".repeat(64), List.of(), List.of());
        when(tradeExecutionService.previewCloseAllPositions(
                "trader-23", BROKER_ACCOUNT_ID, OPERATION_ID)).thenReturn(preview);

        assertThat(service.preview(TARGET_USER_ID, OPERATION_ID, "127.0.0.1", "test-agent").brokerName())
                .isEqualTo("Schwab");

        verify(brokerConfigService).getEffectiveMode("SCHWAB");
        verify(tradeExecutionService).previewCloseAllPositions(
                "trader-23", BROKER_ACCOUNT_ID, OPERATION_ID);
    }

    @Test
    void nonTastytradeSandboxIsRejectedUntilItsAdapterSupportsSandboxTrading() {
        account.setBrokerCode("SCHWAB");
        account.setApiEnvironment("SANDBOX");

        assertThatThrownBy(() -> service.preview(TARGET_USER_ID, OPERATION_ID, "127.0.0.1", "test-agent"))
                .isInstanceOf(BusinessException.class)
                .extracting(exception -> ((BusinessException) exception).getErrorCode())
                .isEqualTo(ErrorCode.BROKER_UNAVAILABLE);

        verifyNoInteractions(tradeExecutionService, operationLogRepository);
    }

    @Test
    void companyScopeDenialStopsBeforeAccountLookupAndBrokerCalls() {
        doThrow(new AccessDeniedException("outside company scope"))
                .when(tenantScopeService).assertCompanyAccess(COMPANY_ID);

        assertThatThrownBy(() -> service.preview(TARGET_USER_ID, OPERATION_ID, "127.0.0.1", "test-agent"))
                .isInstanceOf(AccessDeniedException.class);

        verifyNoInteractions(brokerAccountService, tradeExecutionService, operationLogRepository);
    }

    @Test
    void auditPersistenceFailurePreventsOrderSubmission() {
        when(operationLogRepository.saveAndFlush(any()))
                .thenThrow(new DataAccessResourceFailureException("audit unavailable"));

        assertThatThrownBy(() -> service.execute(
                TARGET_USER_ID, OPERATION_ID, FINGERPRINT, "127.0.0.1", "test-agent"))
                .isInstanceOf(DataAccessResourceFailureException.class);

        verifyNoInteractions(tradeExecutionService);
    }
}
