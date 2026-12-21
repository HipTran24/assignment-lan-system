package com.lan.assignment.common.network;

/**
 * Response DTO cho GET /api/v1/admin/system khop docs/API_CONTRACT.md.
 */
public record SystemStatusDto(
        String lanIp,
        int httpPort,
        int discoveryUdpPort,
        boolean dbPortExposedToLan,
        long usableDiskBytes,
        long uptimeSeconds,
        String serverTime
) {
}
