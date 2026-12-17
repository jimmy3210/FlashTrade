package com.tradex.flashtrade.service;

import com.tradex.flashtrade.audit.AuditLogger;
import com.tradex.flashtrade.dto.admin.LogRetentionScheduleUpdateRequest;
import com.tradex.flashtrade.entity.LogRetentionSchedule;
import com.tradex.flashtrade.exception.BusinessException;
import com.tradex.flashtrade.repository.LogRetentionScheduleRepository;
import com.tradex.flashtrade.security.TenantScopeService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.security.access.AccessDeniedException;

import java.time.LocalTime;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

class LogRetentionScheduleServiceTest {

    private LogRetentionScheduleRepository repository;
    private TenantScopeService tenantScopeService;
    private AuditLogger auditLogger;
    private LogRetentionScheduleService service;

    @BeforeEach
    void setUp() {
        repository = mock(LogRetentionScheduleRepository.class);
        tenantScopeService = mock(TenantScopeService.class);
        auditLogger = mock(AuditLogger.class);
        service = new LogRetentionScheduleService(repository, tenantScopeService, auditLogger);
    }

    @Test
    void savesGlobalScheduleAndAuditsTheChange() {
        LogRetentionSchedule schedule = schedule();
        when(repository.findById(1L)).thenReturn(Optional.of(schedule));
        when(repository.save(any(LogRetentionSchedule.class)))
                .thenAnswer(invocation -> invocation.getArgument(0));

        var result = service.updateSchedule(
                new LogRetentionScheduleUpdateRequest(360, "02:15", "03:45"),
                "127.0.0.1",
                "test-agent");

        assertThat(result.archiveRetentionDays()).isEqualTo(360);
        assertThat(result.startTime()).isEqualTo("02:15");
        assertThat(result.stopTime()).isEqualTo("03:45");
        assertThat(result.timeZone()).isEqualTo("America/New_York");
        verify(repository).save(schedule);
        verify(auditLogger).logOperation(
                any(), any(), any(), any(), any(), any(), any(), any(), any(), any(), any(), any(), any(), any());
    }

    @Test
    void rejectsNonThirtyDayRetentionAndTradingHourWindow() {
        assertThatThrownBy(() -> service.updateSchedule(
                new LogRetentionScheduleUpdateRequest(365, "02:00", "03:45"), null, null))
                .isInstanceOf(BusinessException.class);
        assertThatThrownBy(() -> service.updateSchedule(
                new LogRetentionScheduleUpdateRequest(360, "03:30", "04:01"), null, null))
                .isInstanceOf(BusinessException.class);
        verifyNoInteractions(repository, auditLogger);
    }

    @Test
    void requiresPlatformAdministrator() {
        org.mockito.Mockito.doThrow(new AccessDeniedException("forbidden"))
                .when(tenantScopeService).requirePlatformAdmin();

        assertThatThrownBy(service::getSchedule).isInstanceOf(AccessDeniedException.class);
        verifyNoInteractions(repository, auditLogger);
    }

    private LogRetentionSchedule schedule() {
        LogRetentionSchedule schedule = new LogRetentionSchedule();
        schedule.setId(1L);
        schedule.setArchiveRetentionDays(360);
        schedule.setStartTime(LocalTime.of(2, 0));
        schedule.setStopTime(LocalTime.of(3, 45));
        schedule.setTimeZone("America/New_York");
        return schedule;
    }
}
