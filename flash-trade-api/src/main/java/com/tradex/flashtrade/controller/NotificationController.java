package com.tradex.flashtrade.controller;

import com.tradex.flashtrade.dto.common.ApiResponse;
import com.tradex.flashtrade.dto.notification.NotificationInboxResponse;
import com.tradex.flashtrade.exception.BusinessException;
import com.tradex.flashtrade.exception.ErrorCode;
import com.tradex.flashtrade.security.JwtUserDetails;
import com.tradex.flashtrade.service.NotificationService;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/v1/notifications")
@PreAuthorize("hasRole('TRADER')")
public class NotificationController {

    private final NotificationService notificationService;

    public NotificationController(NotificationService notificationService) {
        this.notificationService = notificationService;
    }

    @GetMapping
    public ResponseEntity<ApiResponse<NotificationInboxResponse>> inbox(
            @AuthenticationPrincipal JwtUserDetails userDetails,
            @RequestParam(defaultValue = "100") int limit) {
        requireTrader(userDetails);
        return ResponseEntity.ok(ApiResponse.success(notificationService.getInbox(userDetails.getId(), limit)));
    }

    @PostMapping("/{id}/read")
    public ResponseEntity<ApiResponse<Void>> markRead(
            @AuthenticationPrincipal JwtUserDetails userDetails,
            @PathVariable Long id) {
        requireTrader(userDetails);
        notificationService.markRead(userDetails.getId(), id);
        return ResponseEntity.ok(ApiResponse.success(null));
    }

    @PostMapping("/read-all")
    public ResponseEntity<ApiResponse<Integer>> markAllRead(
            @AuthenticationPrincipal JwtUserDetails userDetails) {
        requireTrader(userDetails);
        return ResponseEntity.ok(ApiResponse.success(
                notificationService.markAllRead(userDetails.getId())));
    }

    private void requireTrader(JwtUserDetails userDetails) {
        if (userDetails == null || !"TRADER".equals(userDetails.getIdentityType())) {
            throw new BusinessException(ErrorCode.UNAUTHORIZED);
        }
    }
}
