package com.tradex.flashtrade.service;

import com.tradex.flashtrade.audit.AuditLogger;
import com.tradex.flashtrade.dto.admin.CompanyDataRetentionUpdateRequest;
import com.tradex.flashtrade.exception.BusinessException;
import com.tradex.flashtrade.security.TenantScopeService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.access.AccessDeniedException;

import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;

@ExtendWith(MockitoExtension.class)
class CompanyDataRetentionServiceTest {

    @Mock
    private JdbcTemplate jdbc;

    @Mock
    private TenantScopeService tenantScopeService;

    @Mock
    private AuditLogger auditLogger;

    private CompanyDataRetentionService service;

    @BeforeEach
    void setUp() {
        service = new CompanyDataRetentionService(jdbc, tenantScopeService, auditLogger);
    }

    @Test
    void rejectsCompanyOutsideCurrentScopeBeforeReadingPolicy() {
        doThrow(new AccessDeniedException("outside company scope"))
                .when(tenantScopeService).assertCompanyAccess(17L);

        assertThatThrownBy(() -> service.getPolicy(17L))
                .isInstanceOf(AccessDeniedException.class);

        verify(tenantScopeService).assertCompanyAccess(17L);
        verifyNoInteractions(jdbc, auditLogger);
    }

    @Test
    void rejectsRetentionPeriodsOutsideSupportedOptions() {
        assertThatThrownBy(() -> service.updatePolicy(
                17L,
                new CompanyDataRetentionUpdateRequest(91),
                "127.0.0.1",
                "test-agent"))
                .isInstanceOf(BusinessException.class);

        verify(tenantScopeService).assertCompanyAccess(17L);
        verifyNoInteractions(jdbc, auditLogger);
    }
}
