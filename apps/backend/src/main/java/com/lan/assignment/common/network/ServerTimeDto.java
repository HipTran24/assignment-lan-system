package com.lan.assignment.common.network;

/**
 * Response DTO cho GET /api/v1/time (dong bo dong ho RTT/2).
 */
public record ServerTimeDto(
        String serverTime,
        long epochMs
) {
}
