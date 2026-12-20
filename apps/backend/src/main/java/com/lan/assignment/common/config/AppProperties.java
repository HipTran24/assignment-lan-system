package com.lan.assignment.common.config;

import org.springframework.boot.context.properties.ConfigurationProperties;

import java.util.List;

@ConfigurationProperties(prefix = "app")
public record AppProperties(
        Discovery discovery,
        Storage storage
) {
    public record Discovery(
            boolean enabled,
            int udpPort,
            String advertisedHost,
            String magicRequest
    ) {}

    public record Storage(
            String baseDir,
            long minFreeBytes,
            int maxFilesPerSubmission,
            long maxTotalBytesPerSubmission,
            List<String> defaultAllowedExtensions
    ) {}
}
