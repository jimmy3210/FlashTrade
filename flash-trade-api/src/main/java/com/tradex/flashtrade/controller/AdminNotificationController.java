package com.tradex.flashtrade.controller;

import com.tradex.flashtrade.dto.common.ApiResponse;
import com.tradex.flashtrade.dto.notification.BrokerIncidentNotificationSettingsRequest;
import com.tradex.flashtrade.dto.notification.BrokerIncidentNotificationSettingsResponse;
import com.tradex.flashtrade.dto.notification.NotificationCampaignRequest;
import com.tradex.flashtrade.dto.notification.NotificationCampaignResponse;
import com.tradex.flashtrade.service.NotificationService;
import jakarta.validation.Valid;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;

@RestController
@RequestMapping("/api/v1/admin/notifications")
@PreAuthorize("hasAnyRole('ADMIN', 'COMPANY_ADMIN', 'SUPER_ADMIN')")
public class AdminNotificationController {

    private final NotificationService notificationService;

    public AdminNotificationController(NotificationService notificationService) {
        this.notificationService = notificationService;
    }

    @GetMapping("/broker-incident-settings")
    @PreAuthorize("hasRole('SUPER_ADMIN')")
    public ResponseEntity<ApiResponse<BrokerIncidentNotificationSettingsResponse>>
            getBrokerIncidentNotificationSettings() {
        return ResponseEntity.ok(ApiResponse.success(
                notificationService.getBrokerIncidentNotificationSettings()));
    }

    @PutMapping("/broker-incident-settings")
    @PreAuthorize("hasRole('SUPER_ADMIN')")
    public ResponseEntity<ApiResponse<BrokerIncidentNotificationSettingsResponse>>
            updateBrokerIncidentNotificationSettings(
                    @Valid @RequestBody BrokerIncidentNotificationSettingsRequest request) {
        return ResponseEntity.ok(ApiResponse.success(
                notificationService.updateBrokerIncidentNotificationSettings(request)));
    }

    @GetMapping
    public ResponseEntity<ApiResponse<List<NotificationCampaignResponse>>> list() {
        return ResponseEntity.ok(ApiResponse.success(notificationService.listCampaigns()));
    }

    @PostMapping
    public ResponseEntity<ApiResponse<NotificationCampaignResponse>> create(
            @Valid @RequestBody NotificationCampaignRequest request) {
        return ResponseEntity.ok(ApiResponse.success(notificationService.createCampaign(request)));
    }

    @PutMapping("/{id}")
    public ResponseEntity<ApiResponse<Void>> update(
            @PathVariable Long id,
            @Valid @RequestBody NotificationCampaignRequest request) {
        notificationService.updateCampaign(id, request);
        return ResponseEntity.ok(ApiResponse.success(null));
    }

    @PatchMapping("/{id}/deactivate")
    public ResponseEntity<ApiResponse<Void>> deactivate(@PathVariable Long id) {
        notificationService.deactivateCampaign(id);
        return ResponseEntity.ok(ApiResponse.success(null));
    }

    @DeleteMapping("/{id}")
    public ResponseEntity<ApiResponse<Void>> delete(@PathVariable Long id) {
        notificationService.deleteCampaign(id);
        return ResponseEntity.ok(ApiResponse.success(null));
    }
}
