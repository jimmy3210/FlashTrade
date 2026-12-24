package com.tradex.flashtrade.controller;

import com.tradex.flashtrade.dto.admin.CompanyDataRetentionResponse;
import com.tradex.flashtrade.dto.admin.CompanyDataRetentionUpdateRequest;
import com.tradex.flashtrade.dto.common.ApiResponse;
import com.tradex.flashtrade.security.ClientIpResolver;
import com.tradex.flashtrade.service.CompanyDataRetentionService;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.validation.Valid;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/v1/admin/companies/{companyId}/data-retention")
@PreAuthorize("hasAnyRole('COMPANY_ADMIN', 'SUPER_ADMIN')")
public class CompanyDataRetentionController {

    private final CompanyDataRetentionService service;
    private final ClientIpResolver clientIpResolver;

    public CompanyDataRetentionController(
            CompanyDataRetentionService service,
            ClientIpResolver clientIpResolver) {
        this.service = service;
        this.clientIpResolver = clientIpResolver;
    }

    @GetMapping
    public ResponseEntity<ApiResponse<CompanyDataRetentionResponse>> getPolicy(
            @PathVariable Long companyId) {
        return ResponseEntity.ok(ApiResponse.success(service.getPolicy(companyId)));
    }

    @PutMapping
    public ResponseEntity<ApiResponse<CompanyDataRetentionResponse>> updatePolicy(
            @PathVariable Long companyId,
            @Valid @RequestBody CompanyDataRetentionUpdateRequest request,
            HttpServletRequest servletRequest) {
        return ResponseEntity.ok(ApiResponse.success(service.updatePolicy(
                companyId,
                request,
                clientIpResolver.resolve(servletRequest),
                servletRequest.getHeader("User-Agent"))));
    }
}
