package com.lan.assignment.common.network;

import com.lan.assignment.common.config.AppProperties;
import com.lan.assignment.common.storage.StorageService;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;

import java.io.IOException;
import java.lang.management.ManagementFactory;
import java.net.InetSocketAddress;
import java.net.Socket;
import java.time.Instant;
import java.util.Locale;
import java.util.function.BiPredicate;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Tong hop thong so trang thai may chu LAN cho trang /admin/system:
 * IP LAN, cong HTTP/UDP, trang thai khoa cong MySQL 3306 voi LAN, dung luong dia trong,
 * thoi gian hoat dong (uptime) va gio UTC hien tai.
 */
@Service
public class SystemStatusService {

    private static final Logger log = LoggerFactory.getLogger(SystemStatusService.class);
    private static final int DEFAULT_UDP_PORT = 8081;
    private static final int DEFAULT_DB_PORT = 3306;
    private static final int DB_PROBE_TIMEOUT_MS = 150;
    private static final Pattern JDBC_HOST_PORT_PATTERN =
            Pattern.compile("^jdbc:[^:]+://\\[?([^/:\\]]+)]?(?::(\\d+))?");

    private final AppProperties appProperties;
    private final StorageService storageService;
    private final UdpDiscoveryResponder udpDiscoveryResponder;
    private final int httpPort;
    private final String datasourceUrl;
    private final BiPredicate<String, Integer> tcpReachabilityProbe;

    @Autowired
    public SystemStatusService(
            AppProperties appProperties,
            StorageService storageService,
            UdpDiscoveryResponder udpDiscoveryResponder,
            @Value("${server.port:8080}") int httpPort,
            @Value("${spring.datasource.url:}") String datasourceUrl
    ) {
        this(
                appProperties,
                storageService,
                udpDiscoveryResponder,
                httpPort,
                datasourceUrl,
                SystemStatusService::probeTcpPort
        );
    }

    SystemStatusService(
            AppProperties appProperties,
            StorageService storageService,
            UdpDiscoveryResponder udpDiscoveryResponder,
            int httpPort,
            String datasourceUrl,
            BiPredicate<String, Integer> tcpReachabilityProbe
    ) {
        this.appProperties = appProperties;
        this.storageService = storageService;
        this.udpDiscoveryResponder = udpDiscoveryResponder;
        this.httpPort = httpPort;
        this.datasourceUrl = datasourceUrl != null ? datasourceUrl : "";
        this.tcpReachabilityProbe = tcpReachabilityProbe != null
                ? tcpReachabilityProbe
                : SystemStatusService::probeTcpPort;
    }

    public SystemStatusDto getSystemStatus() {
        String lanIp = resolveLanIp();
        int discoveryUdpPort = resolveDiscoveryUdpPort();
        boolean dbPortExposedToLan = isDbPortExposedToLan(lanIp);
        long usableDiskBytes = resolveUsableDiskBytes();
        long uptimeSeconds = Math.max(0L, ManagementFactory.getRuntimeMXBean().getUptime() / 1000L);
        String serverTime = Instant.now().toString();

        return new SystemStatusDto(
                lanIp,
                httpPort,
                discoveryUdpPort,
                dbPortExposedToLan,
                usableDiskBytes,
                uptimeSeconds,
                serverTime
        );
    }

    private String resolveLanIp() {
        AppProperties.Discovery discovery = appProperties != null ? appProperties.discovery() : null;
        if (discovery != null
                && discovery.advertisedHost() != null
                && !discovery.advertisedHost().isBlank()) {
            return discovery.advertisedHost().trim();
        }
        return LanNetworkUtils.resolvePrimaryLanIpv4();
    }

    private int resolveDiscoveryUdpPort() {
        if (udpDiscoveryResponder != null) {
            int boundPort = udpDiscoveryResponder.getBoundPort();
            if (boundPort > 0) {
                return boundPort;
            }
        }
        AppProperties.Discovery discovery = appProperties != null ? appProperties.discovery() : null;
        return discovery != null && discovery.udpPort() > 0 ? discovery.udpPort() : DEFAULT_UDP_PORT;
    }

    private long resolveUsableDiskBytes() {
        try {
            return storageService.getUsableSpaceBytes();
        } catch (IOException ex) {
            log.warn("Khong doc duoc dung luong dia trong tai data/storage: {}", ex.getMessage());
            return 0L;
        }
    }

    boolean isDbPortExposedToLan(String lanIp) {
        DbEndpoint dbEndpoint = parseDatasourceEndpoint(datasourceUrl);
        if (!isLoopbackHost(dbEndpoint.host())) {
            return true;
        }
        if (lanIp == null || lanIp.isBlank() || isLoopbackHost(lanIp)) {
            return false;
        }
        return tcpReachabilityProbe.test(lanIp, dbEndpoint.port());
    }

    static DbEndpoint parseDatasourceEndpoint(String jdbcUrl) {
        if (jdbcUrl == null || jdbcUrl.isBlank()) {
            return new DbEndpoint("127.0.0.1", DEFAULT_DB_PORT);
        }
        Matcher matcher = JDBC_HOST_PORT_PATTERN.matcher(jdbcUrl.trim());
        if (!matcher.find()) {
            return new DbEndpoint("127.0.0.1", DEFAULT_DB_PORT);
        }
        String host = matcher.group(1);
        int port = DEFAULT_DB_PORT;
        if (matcher.group(2) != null) {
            try {
                port = Integer.parseInt(matcher.group(2));
            } catch (NumberFormatException ignored) {
                port = DEFAULT_DB_PORT;
            }
        }
        return new DbEndpoint(host, port);
    }

    static boolean isLoopbackHost(String host) {
        if (host == null || host.isBlank()) {
            return true;
        }
        String normalized = host.trim().toLowerCase(Locale.ROOT);
        return normalized.equals("127.0.0.1")
                || normalized.equals("localhost")
                || normalized.equals("::1")
                || normalized.startsWith("127.");
    }

    private static boolean probeTcpPort(String host, int port) {
        try (Socket socket = new Socket()) {
            socket.connect(new InetSocketAddress(host, port), DB_PROBE_TIMEOUT_MS);
            return true;
        } catch (IOException ex) {
            return false;
        }
    }

    record DbEndpoint(String host, int port) {
    }
}
