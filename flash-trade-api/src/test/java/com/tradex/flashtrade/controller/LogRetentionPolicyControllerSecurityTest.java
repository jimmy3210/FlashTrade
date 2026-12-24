package com.tradex.flashtrade.controller;

import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.user;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.util.List;

import com.tradex.flashtrade.config.ApiJsonConfig;
import com.tradex.flashtrade.config.SecurityConfig;
import com.tradex.flashtrade.dto.admin.LogRetentionPolicyResponse;
import com.tradex.flashtrade.security.AdminUserDetailsService;
import com.tradex.flashtrade.security.ClientIpResolver;
import com.tradex.flashtrade.security.JwtAuthenticationFilter;
import com.tradex.flashtrade.security.JwtTokenProvider;
import com.tradex.flashtrade.security.UserDetailsServiceImpl;
import com.tradex.flashtrade.service.LogRetentionPolicyService;
import com.tradex.flashtrade.service.LogRetentionScheduleService;
import com.tradex.flashtrade.service.TokenBlacklistService;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.WebMvcTest;
import org.springframework.context.annotation.Import;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;

@WebMvcTest(LogRetentionPolicyController.class)
@Import({ApiJsonConfig.class, SecurityConfig.class, JwtAuthenticationFilter.class})
class LogRetentionPolicyControllerSecurityTest {

    @Autowired
    private MockMvc mockMvc;

    @MockitoBean
    private LogRetentionPolicyService service;

    @MockitoBean
    private LogRetentionScheduleService scheduleService;

    @MockitoBean
    private JwtTokenProvider jwtTokenProvider;

    @MockitoBean
    private TokenBlacklistService tokenBlacklistService;

    @MockitoBean
    private UserDetailsServiceImpl userDetailsService;

    @MockitoBean
    private AdminUserDetailsService adminUserDetailsService;

    @MockitoBean
    private ClientIpResolver clientIpResolver;

    @Test
    void regularAdminCannotReadRetentionPolicies() throws Exception {
        mockMvc.perform(get("/api/v1/admin/log-retention-policies")
                        .with(user("admin").roles("ADMIN")))
                .andExpect(status().isForbidden());

        verifyNoInteractions(service);
    }

    @Test
    void regularAdminCannotReadGlobalRetentionSchedule() throws Exception {
        mockMvc.perform(get("/api/v1/admin/log-retention-policies/schedule")
                        .with(user("admin").roles("ADMIN")))
                .andExpect(status().isForbidden());

        verifyNoInteractions(scheduleService);
    }

    @Test
    void superAdminCanReadRetentionPolicies() throws Exception {
        when(service.listPolicies()).thenReturn(List.of(
                new LogRetentionPolicyResponse("LOGIN", true, true, 180, null)));

        mockMvc.perform(get("/api/v1/admin/log-retention-policies")
                        .with(user("super-admin").roles("SUPER_ADMIN")))
                .andExpect(status().isOk())
                        .andExpect(jsonPath("$.data[0].log_type").value("LOGIN"))
                        .andExpect(jsonPath("$.data[0].enabled").value(true))
                        .andExpect(jsonPath("$.data[0].retention_days").value(180));

        verify(service).listPolicies();
    }

    @Test
    void regularAdminCannotUpdateRetentionPolicies() throws Exception {
        mockMvc.perform(put("/api/v1/admin/log-retention-policies/LOGIN")
                        .contentType("application/json")
                        .content("{\"retentionDays\":90,\"enabled\":false}")
                        .with(user("admin").roles("ADMIN")))
                .andExpect(status().isForbidden());

        verifyNoInteractions(service);
    }

    @Test
    void superAdminCanUpdateRetentionPolicy() throws Exception {
        when(clientIpResolver.resolve(org.mockito.ArgumentMatchers.any())).thenReturn("127.0.0.1");
        when(service.updatePolicy(
                org.mockito.ArgumentMatchers.eq("LOGIN"),
                org.mockito.ArgumentMatchers.any(),
                org.mockito.ArgumentMatchers.eq("127.0.0.1"),
                org.mockito.ArgumentMatchers.any()))
                .thenReturn(new LogRetentionPolicyResponse("LOGIN", true, false, 90, null));

        mockMvc.perform(put("/api/v1/admin/log-retention-policies/LOGIN")
                        .contentType("application/json")
                        .content("{\"retention_days\":90,\"enabled\":false}")
                        .header("User-Agent", "test-agent")
                        .with(user("super-admin").roles("SUPER_ADMIN")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.retention_days").value(90));

        verify(service).updatePolicy(
                org.mockito.ArgumentMatchers.eq("LOGIN"),
                org.mockito.ArgumentMatchers.any(),
                org.mockito.ArgumentMatchers.eq("127.0.0.1"),
                org.mockito.ArgumentMatchers.any());
    }
}
