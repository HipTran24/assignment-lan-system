package com.lan.assignment.common.network;

import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.time.Instant;
import java.util.Map;

/**
 * Tra gio UTC server phuc vu dong bo dong ho kieu SNTP don gian:
 * offset = serverTime - (t0 + RTT/2).
 */
@RestController
@RequestMapping("/api/v1")
public class TimeController {

    @GetMapping("/time")
    public Map<String, Object> serverTime() {
        Instant now = Instant.now();
        return Map.of(
                "serverTime", now.toString(),
                "epochMs", now.toEpochMilli()
        );
    }
}
