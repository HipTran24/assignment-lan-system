package com.lan.assignment.common.network;

import org.springframework.http.CacheControl;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * Cung cap thong tin giam sat he thong LAN cho quan tri vien (ADMIN):
 * GET /api/v1/admin/system.
 */
@RestController
@RequestMapping("/api/v1/admin")
public class SystemStatusController {

    private final SystemStatusService systemStatusService;

    public SystemStatusController(SystemStatusService systemStatusService) {
        this.systemStatusService = systemStatusService;
    }

    @GetMapping("/system")
    @PreAuthorize("hasRole('ADMIN')")
    public ResponseEntity<SystemStatusDto> systemStatus() {
        return ResponseEntity.ok()
                .cacheControl(CacheControl.noStore())
                .body(systemStatusService.getSystemStatus());
    }
}
