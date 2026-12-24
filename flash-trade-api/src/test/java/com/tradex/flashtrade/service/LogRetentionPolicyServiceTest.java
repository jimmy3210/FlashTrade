package com.tradex.flashtrade.service;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import java.util.List;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.security.access.AccessDeniedException;

import com.tradex.flashtrade.audit.AuditLogger;
import com.tradex.flashtrade.dto.admin.LogRetentionPolicyUpdateRequest;
import com.tradex.flashtrade.entity.LogRetentionPolicy;
import com.tradex.flashtrade.exception.BusinessException;
import com.tradex.flashtrade.repository.LogRetentionPolicyRepository;
import com.tradex.flashtrade.security.TenantScopeService;

class LogRetentionPolicyServiceTest {

    private LogRetentionPolicyRepository repository;
    private TenantScopeService tenantScopeService;
    private AuditLogger auditLogger;
    private LogRetentionPolicyService service;

    @BeforeEach
    void setUp() {
        repository = org.mockito.Mockito.mock(LogRetentionPolicyRepository.class);
        tenantScopeService = org.mockito.Mockito.mock(TenantScopeService.class);
        auditLogger = org.mockito.Mockito.mock(AuditLogger.class);
        service = new LogRetentionPolicyService(repository, tenantScopeService, auditLogger);
    }

    @Test
    void listPoliciesIncludesUnconfiguredLogTypes() {
        LogRetentionPolicy policy = new LogRetentionPolicy();
        policy.setLogType("LOGIN");
        policy.setRetentionDays(180);
        policy.setEnabled(true);
        when(repository.findAll()).thenReturn(List.of(policy));

        var result = service.listPolicies();

        assertEquals(4, result.size());
        assertTrue(result.stream().anyMatch(item ->
                item.logType().equals("LOGIN") && item.configured() && item.retentionDays() == 180));
        assertTrue(result.stream().anyMatch(item ->
                item.logType().equals("OPERATION") && !item.configured() && item.retentionDays() == null));
    }

    @Test
    void updatePolicyCreatesAndAuditsConfiguredPolicy() {
        when(repository.findByLogType("API_CALL")).thenReturn(null);
        when(repository.save(any(LogRetentionPolicy.class))).thenAnswer(invocation -> {
            LogRetentionPolicy policy = invocation.getArgument(0);
            policy.setId(7L);
            return policy;
        });

        var result = service.updatePolicy(
                "api_call", new LogRetentionPolicyUpdateRequest(90, false), "127.0.0.1", "test");

        assertTrue(result.configured());
        assertEquals("API_CALL", result.logType());
        assertEquals(90, result.retentionDays());
        assertFalse(result.enabled());
        ArgumentCaptor<LogRetentionPolicy> policyCaptor = ArgumentCaptor.forClass(LogRetentionPolicy.class);
        verify(repository).save(policyCaptor.capture());
        assertEquals("API_CALL", policyCaptor.getValue().getLogType());
        assertEquals(90, policyCaptor.getValue().getRetentionDays());
        verify(auditLogger).logOperation(
                any(), any(), any(), any(), any(), any(), any(), any(), any(), any(), any(), any(), any(), any());
    }

    @Test
    void updatePolicyRejectsUnknownLogType() {
        assertThrows(
                BusinessException.class,
                () -> service.updatePolicy("TRADES", new LogRetentionPolicyUpdateRequest(30, false), null, null));

        verifyNoInteractions(repository, auditLogger);
    }

    @Test
    void updatePolicyRejectsInvalidRetentionDays() {
        assertThrows(
                BusinessException.class,
                () -> service.updatePolicy("LOGIN", new LogRetentionPolicyUpdateRequest(0, false), null, null));

        verifyNoInteractions(repository, auditLogger);
    }

    @Test
    void listPoliciesRequiresPlatformAdministrator() {
        org.mockito.Mockito.doThrow(new AccessDeniedException("forbidden"))
                .when(tenantScopeService).requirePlatformAdmin();

        assertThrows(AccessDeniedException.class, () -> service.listPolicies());
        verifyNoInteractions(repository, auditLogger);
    }
}
