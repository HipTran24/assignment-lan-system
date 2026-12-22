package com.lan.assignment.common.network;

import org.springframework.http.CacheControl;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.time.Instant;

/**
 * Tra gio UTC server (ISO-8601 + epochMs) phuc vu dong bo dong ho kieu SNTP don gian:
 * offset = serverTime - (t0 + RTT/2).
 * Tat cache HTTP (no-store) de client luon do duoc RTT thuc.
 */
@RestController
@RequestMapping("/api/v1")
public class TimeController {

    @GetMapping("/time")
    public ResponseEntity<ServerTimeDto> serverTime() {
        Instant now = Instant.now();
        ServerTimeDto payload = new ServerTimeDto(now.toString(), now.toEpochMilli());
        return ResponseEntity.ok()
                .cacheControl(CacheControl.noStore())
                .body(payload);
    }
}
