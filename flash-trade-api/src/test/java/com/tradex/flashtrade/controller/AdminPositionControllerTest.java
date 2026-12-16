package com.tradex.flashtrade.controller;

import com.tradex.flashtrade.security.ClientIpResolver;
import com.tradex.flashtrade.security.TenantScopeService;
import com.tradex.flashtrade.service.AdminCloseAllPositionsService;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.jdbc.core.JdbcTemplate;

import java.util.List;
import java.util.OptionalLong;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class AdminPositionControllerTest {

    @Mock
    private JdbcTemplate jdbc;

    @Mock
    private TenantScopeService tenantScopeService;

    @Mock
    private AdminCloseAllPositionsService adminCloseAllPositionsService;

    @Test
    void noAccountsReturnEmptyPositionsAndQueryUsesCurrentUserColumn() {
        when(tenantScopeService.currentCompanyScope()).thenReturn(OptionalLong.empty());
        when(jdbc.queryForList(anyString())).thenReturn(List.of());
        AdminPositionController controller = new AdminPositionController(
                jdbc,
                tenantScopeService,
                adminCloseAllPositionsService,
                new ClientIpResolver(""));

        var response = controller.listPositions();

        assertThat(response.getBody()).isNotNull();
        assertThat(response.getBody().data()).isEmpty();
        ArgumentCaptor<String> sql = ArgumentCaptor.forClass(String.class);
        verify(jdbc).queryForList(sql.capture());
        assertThat(sql.getValue())
                .contains("u.user_name AS current_binding_username")
                .contains("ORDER BY a.company_id, u.user_name,")
                .doesNotContain("u.username");
    }
}
