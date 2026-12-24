package com.tradex.flashtrade.controller;

import java.util.List;

import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import com.tradex.flashtrade.dto.admin.LogRetentionPolicyResponse;
import com.tradex.flashtrade.dto.admin.LogRetentionPolicyUpdateRequest;
import com.tradex.flashtrade.dto.admin.LogRetentionScheduleResponse;
import com.tradex.flashtrade.dto.admin.LogRetentionScheduleUpdateRequest;
import com.tradex.flashtrade.dto.common.ApiResponse;
import com.tradex.flashtrade.security.ClientIpResolver;
import com.tradex.flashtrade.service.LogRetentionScheduleService;
import com.tradex.flashtrade.service.LogRetentionPolicyService;

import jakarta.validation.Valid;
import jakarta.servlet.http.HttpServletRequest;

@RestController
@RequestMapping("/api/v1/admin/log-retention-policies")
@PreAuthorize("hasRole('SUPER_ADMIN')")
public class LogRetentionPolicyController {

    private final LogRetentionPolicyService service;
    private final LogRetentionScheduleService scheduleService;
    private final ClientIpResolver clientIpResolver;

    public LogRetentionPolicyController(
            LogRetentionPolicyService service,
            LogRetentionScheduleService scheduleService,
            ClientIpResolver clientIpResolver) {
        this.service = service;
        this.scheduleService = scheduleService;
        this.clientIpResolver = clientIpResolver;
    }

    @GetMapping
    public ResponseEntity<ApiResponse<List<LogRetentionPolicyResponse>>> listPolicies() {
        return ResponseEntity.ok(ApiResponse.success(service.listPolicies()));
    }

    @PutMapping("/{logType}")
    public ResponseEntity<ApiResponse<LogRetentionPolicyResponse>> updatePolicy(
            @PathVariable String logType,
            @Valid @RequestBody LogRetentionPolicyUpdateRequest request,
            HttpServletRequest servletRequest) {
        return ResponseEntity.ok(ApiResponse.success(service.updatePolicy(
                logType,
                request,
                clientIpResolver.resolve(servletRequest),
                servletRequest.getHeader("User-Agent"))));
    }

    @GetMapping("/schedule")
    public ResponseEntity<ApiResponse<LogRetentionScheduleResponse>> getSchedule() {
        return ResponseEntity.ok(ApiResponse.success(scheduleService.getSchedule()));
    }

    @PutMapping("/schedule")
    public ResponseEntity<ApiResponse<LogRetentionScheduleResponse>> updateSchedule(
            @Valid @RequestBody LogRetentionScheduleUpdateRequest request,
            HttpServletRequest servletRequest) {
        return ResponseEntity.ok(ApiResponse.success(scheduleService.updateSchedule(
                request,
                clientIpResolver.resolve(servletRequest),
                servletRequest.getHeader("User-Agent"))));
    }
}
