package com.tradex.flashtrade.service;

import com.tradex.flashtrade.entity.LogRetentionPolicy;
import com.tradex.flashtrade.repository.LogRetentionPolicyRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.RowMapper;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionStatus;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.inOrder;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

class LogRetentionBatchServiceTest {

    private JdbcTemplate jdbcTemplate;
    private LogRetentionPolicyRepository policyRepository;
    private PlatformTransactionManager transactionManager;
    private LogRetentionBatchService service;

    @BeforeEach
    void setUp() {
        jdbcTemplate = mock(JdbcTemplate.class);
        policyRepository = mock(LogRetentionPolicyRepository.class);
        transactionManager = mock(PlatformTransactionManager.class);
        when(transactionManager.getTransaction(any()))
                .thenReturn(mock(TransactionStatus.class));
        service = new LogRetentionBatchService(
                jdbcTemplate, policyRepository, transactionManager);
    }

    @Test
    void archivesBeforeDeletingAndKeepsUnresolvedSystemEventsInActiveTable() {
        LogRetentionPolicy policy = policy("SYSTEM_EVENT", true);
        when(policyRepository.findByLogType("SYSTEM_EVENT")).thenReturn(policy);
        when(jdbcTemplate.query(
                anyString(),
                any(RowMapper.class),
                any(Object[].class)))
                .thenAnswer(invocation -> {
                    String sql = invocation.getArgument(0);
                    assertThat(sql).contains("system_event_log").contains("resolved = 1");
                    return List.of(42L);
                });
        when(jdbcTemplate.update(anyString(), any(Object[].class))).thenReturn(1);

        var result = service.processBatch(policy, 360);

        assertThat(result.archived()).isEqualTo(1);
        assertThat(result.purged()).isEqualTo(1);
        var calls = inOrder(jdbcTemplate);
        calls.verify(jdbcTemplate).update(
                org.mockito.ArgumentMatchers.argThat(sql ->
                        sql.contains("INSERT INTO `system_event_log_archive`")),
                any(Object[].class));
        calls.verify(jdbcTemplate).update(
                org.mockito.ArgumentMatchers.argThat(sql ->
                        sql.startsWith("DELETE FROM `system_event_log`")),
                any(Object[].class));
        calls.verify(jdbcTemplate).update(
                org.mockito.ArgumentMatchers.argThat(sql ->
                        sql.startsWith("DELETE FROM `system_event_log_archive`")),
                any(Object[].class));
    }

    @Test
    void disabledPolicyDoesNotReadOrDeleteLogRows() {
        LogRetentionPolicy policy = policy("LOGIN", false);
        when(policyRepository.findByLogType("LOGIN")).thenReturn(policy);

        var result = service.processBatch(policy, 360);

        assertThat(result.processed()).isZero();
        verifyNoInteractions(jdbcTemplate);
    }

    private LogRetentionPolicy policy(String type, boolean enabled) {
        LogRetentionPolicy policy = new LogRetentionPolicy();
        policy.setLogType(type);
        policy.setRetentionDays(180);
        policy.setEnabled(enabled);
        return policy;
    }
}
