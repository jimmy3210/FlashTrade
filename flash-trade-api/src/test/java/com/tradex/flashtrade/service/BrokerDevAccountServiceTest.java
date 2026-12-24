package com.tradex.flashtrade.service;

import com.tradex.flashtrade.dto.admin.BrokerDevAccountResponse;
import com.tradex.flashtrade.exception.BusinessException;
import com.tradex.flashtrade.security.TenantScopeService;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentMatchers;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.RowMapper;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.contains;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class BrokerDevAccountServiceTest {

    @Mock
    private JdbcTemplate jdbc;

    @Mock
    private TenantScopeService tenantScopeService;

    @Mock
    private BrokerCredentialEncryptionService encryptionService;

    @Test
    void refusesToDeleteDeveloperAccountStillReferencedByBrokerAccount() {
        BrokerDevAccountService service =
                new BrokerDevAccountService(jdbc, tenantScopeService, encryptionService);
        when(jdbc.query(contains("JOIN t_broker b"),
                ArgumentMatchers.<RowMapper<BrokerDevAccountResponse>>any(), eq(8L)))
                .thenReturn(List.of(response()));
        when(jdbc.query(contains("FOR UPDATE"),
                ArgumentMatchers.<RowMapper<Long>>any(), eq(8L)))
                .thenReturn(List.of(8L));
        when(jdbc.queryForObject(contains("FROM t_broker_account"), eq(Integer.class), eq(8L)))
                .thenReturn(1);

        assertThatThrownBy(() -> service.deleteAccount(8L))
                .isInstanceOf(BusinessException.class)
                .hasMessageContaining("仍被券商账户引用");

        verify(jdbc, never()).update(anyString(), ArgumentMatchers.<Object[]>any());
    }

    private BrokerDevAccountResponse response() {
        return new BrokerDevAccountResponse(
                8L, 3L, "schwab", "Charles Schwab", true,
                true, true, null, null);
    }
}
