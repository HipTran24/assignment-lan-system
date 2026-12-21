package com.lan.assignment.auth.security;

import com.lan.assignment.common.error.ApiException;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Component;

import java.time.Clock;
import java.util.ArrayDeque;
import java.util.Deque;
import java.util.Locale;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;

/**
 * Gioi han tan suat dang nhap trong RAM (cua so truot 60 giay):
 * - Toi da 20 requests / phut / IP
 * - Toi da 10 requests / phut / username
 */
@Component
public class LoginRateLimiter {

    public static final int MAX_REQUESTS_PER_IP = 20;
    public static final int MAX_REQUESTS_PER_USERNAME = 10;
    public static final long WINDOW_MS = 60_000L;
    private static final int CLEANUP_INTERVAL = 256;

    private final Clock clock;
    private final ConcurrentHashMap<String, Deque<Long>> ipBuckets = new ConcurrentHashMap<>();
    private final ConcurrentHashMap<String, Deque<Long>> usernameBuckets = new ConcurrentHashMap<>();
    private final AtomicInteger operationCounter = new AtomicInteger();

    @Autowired
    public LoginRateLimiter() {
        this(Clock.systemUTC());
    }

    public LoginRateLimiter(Clock clock) {
        this.clock = clock;
    }

    public void checkRateLimit(String clientIp, String username) {
        long nowMs = clock.millis();
        maybeCleanup(nowMs);

        String ipKey = (clientIp == null || clientIp.isBlank()) ? "unknown" : clientIp.trim();
        if (!tryAcquire(ipBuckets, ipKey, MAX_REQUESTS_PER_IP, nowMs)) {
            throw new ApiException(
                    HttpStatus.TOO_MANY_REQUESTS,
                    "RATE_LIMITED",
                    "Quá nhiều yêu cầu đăng nhập từ địa chỉ IP này (tối đa 20 lần/phút). Vui lòng thử lại sau."
            );
        }

        String userKey = (username == null) ? "" : username.trim().toLowerCase(Locale.ROOT);
        if (!userKey.isEmpty() && !tryAcquire(usernameBuckets, userKey, MAX_REQUESTS_PER_USERNAME, nowMs)) {
            throw new ApiException(
                    HttpStatus.TOO_MANY_REQUESTS,
                    "RATE_LIMITED",
                    "Quá nhiều yêu cầu đăng nhập cho tài khoản này (tối đa 10 lần/phút). Vui lòng thử lại sau."
            );
        }
    }

    public void clear() {
        ipBuckets.clear();
        usernameBuckets.clear();
    }

    private boolean tryAcquire(
            ConcurrentHashMap<String, Deque<Long>> buckets,
            String key,
            int maxRequests,
            long nowMs
    ) {
        long cutoff = nowMs - WINDOW_MS;
        AtomicBoolean allowed = new AtomicBoolean(false);
        buckets.compute(key, (k, existing) -> {
            Deque<Long> timestamps = (existing != null) ? existing : new ArrayDeque<>(maxRequests + 1);
            while (!timestamps.isEmpty() && timestamps.peekFirst() <= cutoff) {
                timestamps.pollFirst();
            }
            if (timestamps.size() < maxRequests) {
                timestamps.addLast(nowMs);
                allowed.set(true);
            }
            return timestamps.isEmpty() ? null : timestamps;
        });
        return allowed.get();
    }

    private void maybeCleanup(long nowMs) {
        if ((operationCounter.incrementAndGet() & (CLEANUP_INTERVAL - 1)) != 0) {
            return;
        }
        long cutoff = nowMs - WINDOW_MS;
        evictExpired(ipBuckets, cutoff);
        evictExpired(usernameBuckets, cutoff);
    }

    private static void evictExpired(ConcurrentHashMap<String, Deque<Long>> buckets, long cutoff) {
        for (String key : buckets.keySet()) {
            buckets.computeIfPresent(key, (k, timestamps) -> {
                while (!timestamps.isEmpty() && timestamps.peekFirst() <= cutoff) {
                    timestamps.pollFirst();
                }
                return timestamps.isEmpty() ? null : timestamps;
            });
        }
    }
}
