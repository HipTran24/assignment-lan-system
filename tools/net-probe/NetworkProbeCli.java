import java.io.BufferedInputStream;
import java.io.ByteArrayOutputStream;
import java.io.EOFException;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.CookieManager;
import java.net.CookiePolicy;
import java.net.DatagramPacket;
import java.net.DatagramSocket;
import java.net.HttpCookie;
import java.net.Inet4Address;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.net.InterfaceAddress;
import java.net.NetworkInterface;
import java.net.Socket;
import java.net.SocketException;
import java.net.SocketTimeoutException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpHeaders;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.time.ZonedDateTime;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Enumeration;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * NetworkProbeCli — Pure Java 25 cross-platform LAN & HTTP/1.1 protocol verification suite
 * (runs standalone on Windows & macOS with zero external dependencies).
 *
 * Capabilities (TC16, TC17, TC18):
 *   1. UDP Broadcast Discovery (:8081) across 255.255.255.255 & directed subnet broadcasts
 *   2. TCP 3-way handshake RTT (:8080 OPEN) & MySQL LAN isolation (:3306 CLOSED/REFUSED)
 *   3. SNTP-style Clock Sync (GET /api/v1/time): RTT & offset = serverTime - (t0 + RTT/2)
 *   4. Optional Authenticated Session + CSRF Login (LANSUBMIT_SESSION + XSRF-TOKEN)
 *   5. HTTP/1.1 Keep-Alive vs Fresh TCP Socket (Connection: close) 10-request benchmark
 *   6. HTTP/1.1 ETag / If-None-Match -> 304 Not Modified & Range: bytes=0-63 -> 206 Partial Content
 *   7. Raw HTTP/1.1 Wire Verification of Transfer-Encoding: chunked on Streaming ZIP Export
 *
 * Usage:
 *   javac --release 25 -Xlint:all tools/net-probe/NetworkProbeCli.java
 *   java -cp tools/net-probe NetworkProbeCli [host] [httpPort] [udpPort] \
 *        [--auto-auth | --username=<user> --password=<pass>] \
 *        [--assignment-id=<id>] [--download-url=<url>] [--zip-url=<url>] \
 *        [--cookie=<cookie>] [--json-out=<path>] [--strict]
 */
public class NetworkProbeCli {

    private static final String MAGIC = "DISCOVER_ASSIGNMENT_LAN";
    private static final String DEFAULT_TEACHER_USER = "gv.nguyen";
    private static final String DEFAULT_SEED_PASSWORD = "Demo@123";

    private static final int UDP_SO_TIMEOUT_MS = 1000;
    private static final int[] UDP_RETRY_BACKOFFS_MS = {200, 400, 800};
    private static final int BENCHMARK_ITERATIONS = 10;

    private static final Pattern EPOCH_MS_PATTERN = Pattern.compile(
            "\"(?:epochMillis|serverTimeMillis|serverEpochMillis|timestampMillis|epochMs|nowMillis|serverTime|timestamp)\"\\s*:\\s*(\\d{12,15})"
    );
    private static final Pattern ISO_TIME_NAMED_PATTERN = Pattern.compile(
            "\"(?:serverTime|isoTime|utcTime|utc|timestamp|now|time)\"\\s*:\\s*\"([^\"]+)\""
    );
    private static final Pattern ANY_ISO_PATTERN = Pattern.compile(
            "\"(\\d{4}-\\d{2}-\\d{2}T\\d{2}:\\d{2}:\\d{2}(?:\\.\\d+)?(?:Z|[+-]\\d{2}:?\\d{2}))\""
    );
    private static final Pattern ROLE_PATTERN = Pattern.compile("\"role\"\\s*:\\s*\"([A-Z_]+)\"");

    private record CliConfig(
            String host,
            int httpPort,
            int udpPort,
            boolean autoAuth,
            String username,
            String password,
            Long assignmentId,
            String downloadUrl,
            String zipUrl,
            String manualCookie,
            String jsonOutPath,
            boolean strict,
            boolean showHelp
    ) {
        boolean shouldAuthenticate() {
            return autoAuth || (username != null && !username.isBlank());
        }

        String effectiveUsername() {
            if (username != null && !username.isBlank()) {
                return username;
            }
            return autoAuth ? DEFAULT_TEACHER_USER : null;
        }

        String effectivePassword() {
            if (password != null && !password.isEmpty()) {
                return password;
            }
            return DEFAULT_SEED_PASSWORD;
        }
    }

    private record SummaryRow(
            String id,
            String checkName,
            String status,
            String details,
            boolean mandatory
    ) {
    }

    private static final class ProbeReportMetrics {
        boolean udpReachable = false;
        double udpLatencyMs = -1.0;
        String udpResponderIp = "";
        String udpPayload = "";

        boolean tcpHttpOpen = false;
        double tcpHttpRttMs = -1.0;
        boolean tcpMysqlIsolated = false;

        long clockT0 = 0L;
        long clockT1 = 0L;
        long clockRttMs = -1L;
        double clockPreciseRttMs = -1.0;
        long serverTimeMs = 0L;
        double clockOffsetMs = 0.0;

        boolean authenticated = false;
        String authenticatedUser = "";
        String authenticatedRole = "";

        double keepAliveTotalMs = -1.0;
        double keepAliveAvgMs = -1.0;
        double newConnTotalMs = -1.0;
        double newConnAvgMs = -1.0;
        double speedupFactor = -1.0;

        Boolean etag304Passed = null;
        Boolean range206Passed = null;
        Boolean zipChunkedPassed = null;
        int zipChunkCount = 0;
        long zipTotalBytes = 0L;
    }

    private static final class SessionContext {
        final CookieManager cookieManager = new CookieManager(null, CookiePolicy.ACCEPT_ALL);
        final HttpClient client = HttpClient.newBuilder()
                .version(HttpClient.Version.HTTP_1_1)
                .cookieHandler(cookieManager)
                .connectTimeout(Duration.ofSeconds(5))
                .build();
        final String manualCookie;
        String authenticatedRole = "";
        String temporaryCleanupUrl = null;

        SessionContext(String manualCookie) {
            this.manualCookie = manualCookie;
        }

        Optional<String> findCookieValue(String name) {
            for (HttpCookie cookie : cookieManager.getCookieStore().getCookies()) {
                if (name.equalsIgnoreCase(cookie.getName())
                        && cookie.getValue() != null
                        && !cookie.getValue().isBlank()) {
                    return Optional.of(cookie.getValue());
                }
            }
            if (manualCookie != null && !manualCookie.isBlank()) {
                for (String part : manualCookie.split(";")) {
                    String trimmed = part.trim();
                    int eq = trimmed.indexOf('=');
                    if (eq > 0 && name.equalsIgnoreCase(trimmed.substring(0, eq).trim())) {
                        return Optional.of(trimmed.substring(eq + 1).trim());
                    }
                }
            }
            return Optional.empty();
        }

        String buildRawCookieHeader() {
            Map<String, String> merged = new LinkedHashMap<>();
            if (manualCookie != null && !manualCookie.isBlank()) {
                for (String part : manualCookie.split(";")) {
                    String trimmed = part.trim();
                    int eq = trimmed.indexOf('=');
                    if (eq > 0) {
                        merged.put(trimmed.substring(0, eq).trim(), trimmed.substring(eq + 1).trim());
                    }
                }
            }
            for (HttpCookie cookie : cookieManager.getCookieStore().getCookies()) {
                if (cookie.getValue() != null && !cookie.getValue().isEmpty()) {
                    merged.put(cookie.getName(), cookie.getValue());
                }
            }
            if (merged.isEmpty()) {
                return null;
            }
            StringBuilder sb = new StringBuilder();
            for (Map.Entry<String, String> entry : merged.entrySet()) {
                if (!sb.isEmpty()) {
                    sb.append("; ");
                }
                sb.append(entry.getKey()).append('=').append(entry.getValue());
            }
            return sb.toString();
        }

        void applyAuthHeaders(HttpRequest.Builder builder, boolean includeCsrf) {
            if (manualCookie != null && !manualCookie.isBlank()
                    && cookieManager.getCookieStore().getCookies().isEmpty()) {
                builder.header("Cookie", manualCookie);
            }
            if (includeCsrf) {
                findCookieValue("XSRF-TOKEN").ifPresent(token -> builder.header("X-XSRF-TOKEN", token));
            }
        }
    }

    private record DiscoveredEndpoints(String downloadUrl, String zipUrl) {
    }

    private record RawChunkedResult(
            int statusCode,
            boolean hasChunkedHeader,
            List<String> transferEncodingValues,
            int chunkCount,
            long totalBytes,
            boolean hasPkMagic,
            double elapsedMs
    ) {
    }

    public static void main(String[] args) throws Exception {
        CliConfig config = parseArgs(args);
        if (config.showHelp()) {
            printUsage();
            return;
        }

        System.out.println("==============================================================================================");
        System.out.println("  NetworkProbeCli — Assignment LAN Protocol & Socket Verification Suite (Java "
                + Runtime.version().feature() + ")");
        System.out.printf("  Target Host: %s | HTTP Port: %d | UDP Discovery Port: %d | Strict: %s%n",
                config.host(), config.httpPort(), config.udpPort(), config.strict());
        System.out.println("==============================================================================================");

        List<SummaryRow> summary = new ArrayList<>();
        ProbeReportMetrics metrics = new ProbeReportMetrics();
        SessionContext session = new SessionContext(config.manualCookie());

        try {
            probeUdpDiscovery(config.udpPort(), summary, metrics);
            probeTcpHttpPort(config.host(), config.httpPort(), summary, metrics);
            probeTcpMysqlIsolation(config.host(), 3306, summary, metrics);
            probeClockSync(config.host(), config.httpPort(), session, summary, metrics);

            if (config.shouldAuthenticate()) {
                authenticateSession(
                        config.host(),
                        config.httpPort(),
                        config.effectiveUsername(),
                        config.effectivePassword(),
                        session,
                        summary,
                        metrics
                );
            }

            probeKeepAliveVsNewConnection(config.host(), config.httpPort(), session, summary, metrics);

            DiscoveredEndpoints endpoints = resolveProtocolEndpoints(config, session, metrics);
            probeDownloadProtocols(
                    endpoints.downloadUrl(),
                    config.downloadUrl() != null || config.shouldAuthenticate(),
                    session,
                    summary,
                    metrics
            );
            probeZipChunkedExport(
                    endpoints.zipUrl(),
                    config.zipUrl() != null || config.shouldAuthenticate(),
                    session,
                    summary,
                    metrics
            );
        } finally {
            cleanupTemporaryProbeFile(session);
        }

        printSummaryTable(summary);

        boolean allExecutedPassed = summary.stream()
                .noneMatch(row -> "FAIL".equalsIgnoreCase(row.status()));
        boolean allMandatoryPassed = summary.stream()
                .filter(SummaryRow::mandatory)
                .allMatch(row -> "PASS".equalsIgnoreCase(row.status()) || "WARN".equalsIgnoreCase(row.status()));

        if (config.jsonOutPath() != null && !config.jsonOutPath().isBlank()) {
            writeJsonReport(Path.of(config.jsonOutPath()), config, metrics, summary, allExecutedPassed);
            System.out.printf("%n[JSON] Wrote structured protocol verification report to: %s%n", config.jsonOutPath());
        }

        if (config.strict() && (!allExecutedPassed || !allMandatoryPassed)) {
            System.err.println("[STRICT] One or more protocol verification checks failed.");
            System.exit(1);
        }
    }

    private static CliConfig parseArgs(String[] args) {
        List<String> positional = new ArrayList<>();
        boolean autoAuth = false;
        String username = null;
        String password = null;
        Long assignmentId = null;
        String downloadUrl = null;
        String zipUrl = null;
        String cookie = null;
        String jsonOutPath = null;
        boolean strict = false;
        boolean showHelp = false;

        for (int i = 0; i < args.length; i++) {
            String arg = args[i];
            if ("--help".equals(arg) || "-h".equals(arg)) {
                showHelp = true;
            } else if ("--auto-auth".equals(arg)) {
                autoAuth = true;
            } else if ("--strict".equals(arg)) {
                strict = true;
            } else if (arg.startsWith("--username=")) {
                username = arg.substring("--username=".length()).trim();
            } else if ("--username".equals(arg) && i + 1 < args.length) {
                username = args[++i].trim();
            } else if (arg.startsWith("--password=")) {
                password = arg.substring("--password=".length());
            } else if ("--password".equals(arg) && i + 1 < args.length) {
                password = args[++i];
            } else if (arg.startsWith("--assignment-id=")) {
                assignmentId = Long.parseLong(arg.substring("--assignment-id=".length()).trim());
            } else if ("--assignment-id".equals(arg) && i + 1 < args.length) {
                assignmentId = Long.parseLong(args[++i].trim());
            } else if (arg.startsWith("--download-url=")) {
                downloadUrl = arg.substring("--download-url=".length()).trim();
            } else if ("--download-url".equals(arg) && i + 1 < args.length) {
                downloadUrl = args[++i].trim();
            } else if (arg.startsWith("--zip-url=")) {
                zipUrl = arg.substring("--zip-url=".length()).trim();
            } else if ("--zip-url".equals(arg) && i + 1 < args.length) {
                zipUrl = args[++i].trim();
            } else if (arg.startsWith("--cookie=")) {
                cookie = arg.substring("--cookie=".length()).trim();
            } else if ("--cookie".equals(arg) && i + 1 < args.length) {
                cookie = args[++i].trim();
            } else if (arg.startsWith("--json-out=")) {
                jsonOutPath = arg.substring("--json-out=".length()).trim();
            } else if ("--json-out".equals(arg) && i + 1 < args.length) {
                jsonOutPath = args[++i].trim();
            } else if (!arg.startsWith("--")) {
                positional.add(arg);
            }
        }

        String host = !positional.isEmpty() ? positional.get(0) : "127.0.0.1";
        int httpPort = positional.size() > 1 ? Integer.parseInt(positional.get(1)) : 8080;
        int udpPort = positional.size() > 2 ? Integer.parseInt(positional.get(2)) : 8081;

        return new CliConfig(
                host,
                httpPort,
                udpPort,
                autoAuth,
                username,
                password,
                assignmentId,
                downloadUrl,
                zipUrl,
                cookie,
                jsonOutPath,
                strict,
                showHelp
        );
    }

    private static void printUsage() {
        System.out.println("Usage:");
        System.out.println("  java -cp tools/net-probe NetworkProbeCli [host] [httpPort] [udpPort] \\");
        System.out.println("       [--auto-auth | --username=<user> --password=<pass>] \\");
        System.out.println("       [--assignment-id=<id>] [--download-url=<url>] [--zip-url=<url>] \\");
        System.out.println("       [--cookie=<cookie>] [--json-out=<path>] [--strict]");
        System.out.println();
        System.out.println("Examples:");
        System.out.println("  # 1. Quick unauthenticated LAN & Socket check (TC17 & SNTP RTT/2):");
        System.out.println("  java -cp tools/net-probe NetworkProbeCli 192.168.1.10 8080 8081");
        System.out.println();
        System.out.println("  # 2. Full authenticated protocol self-test (TC16 + TC17 + JSON report):");
        System.out.println("  java -cp tools/net-probe NetworkProbeCli 192.168.1.10 8080 8081 \\");
        System.out.println("       --auto-auth --strict --json-out=data/net-probe-report.json");
        System.out.println();
        System.out.println("  # 3. Explicit file download & ZIP export URLs:");
        System.out.println("  java -cp tools/net-probe NetworkProbeCli 192.168.1.10 8080 8081 \\");
        System.out.println("       --username=gv.nguyen --password=Demo@123 \\");
        System.out.println("       --download-url=http://192.168.1.10:8080/api/v1/assignment-files/1/download \\");
        System.out.println("       --zip-url=\"http://192.168.1.10:8080/api/v1/assignments/1/export?type=files\"");
    }

    private static void probeUdpDiscovery(
            int udpPort,
            List<SummaryRow> summary,
            ProbeReportMetrics metrics
    ) {
        List<InetAddress> broadcastTargets = discoverBroadcastTargets();
        System.out.printf("%n[1] UDP Broadcast Discovery (port %d, SO_TIMEOUT=%dms, targets=%s)%n",
                udpPort, UDP_SO_TIMEOUT_MS, formatAddresses(broadcastTargets));

        try (DatagramSocket socket = new DatagramSocket()) {
            socket.setBroadcast(true);
            socket.setSoTimeout(UDP_SO_TIMEOUT_MS);
            byte[] payload = MAGIC.getBytes(StandardCharsets.UTF_8);

            int totalAttempts = 1 + UDP_RETRY_BACKOFFS_MS.length;
            for (int attempt = 1; attempt <= totalAttempts; attempt++) {
                if (attempt > 1) {
                    int backoffMs = UDP_RETRY_BACKOFFS_MS[attempt - 2];
                    System.out.printf("    Retry %d/%d after exponential backoff %d ms...%n",
                            attempt - 1, UDP_RETRY_BACKOFFS_MS.length, backoffMs);
                    sleepQuietly(backoffMs);
                }

                long t0 = System.nanoTime();
                int sentTargets = 0;
                for (InetAddress target : broadcastTargets) {
                    try {
                        socket.send(new DatagramPacket(payload, payload.length, target, udpPort));
                        sentTargets++;
                    } catch (IOException sendEx) {
                        System.out.printf("    [warn] send to %s:%d failed: %s%n",
                                target.getHostAddress(), udpPort, sendEx.getMessage());
                    }
                }

                if (sentTargets == 0) {
                    continue;
                }

                byte[] buf = new byte[1024];
                DatagramPacket reply = new DatagramPacket(buf, buf.length);
                try {
                    socket.receive(reply);
                    double latencyMs = (System.nanoTime() - t0) / 1_000_000.0;
                    String json = new String(
                            reply.getData(),
                            reply.getOffset(),
                            reply.getLength(),
                            StandardCharsets.UTF_8
                    ).trim();
                    String responderIp = reply.getAddress().getHostAddress();

                    metrics.udpReachable = true;
                    metrics.udpLatencyMs = latencyMs;
                    metrics.udpResponderIp = responderIp;
                    metrics.udpPayload = json;

                    System.out.printf("    PASS (attempt %d/%d, %.2f ms) from %s -> %s%n",
                            attempt, totalAttempts, latencyMs, responderIp, json);
                    summary.add(new SummaryRow(
                            "1",
                            "UDP Broadcast Discovery (:" + udpPort + ")",
                            "PASS",
                            String.format(Locale.US, "%.2f ms from %s %s", latencyMs, responderIp, truncate(json, 40)),
                            true
                    ));
                    return;
                } catch (SocketTimeoutException timeout) {
                    System.out.printf("    Timeout on attempt %d/%d (%d ms)%n",
                            attempt, totalAttempts, UDP_SO_TIMEOUT_MS);
                }
            }

            System.out.println("    FAIL: No UDP discovery reply received (verify firewall / Wi-Fi AP isolation).");
            summary.add(new SummaryRow(
                    "1",
                    "UDP Broadcast Discovery (:" + udpPort + ")",
                    "FAIL",
                    "Timeout after 1 + 3 retries (check UDP firewall / AP isolation)",
                    true
            ));
        } catch (IOException ex) {
            System.out.println("    ERROR: " + ex.getMessage());
            summary.add(new SummaryRow(
                    "1",
                    "UDP Broadcast Discovery (:" + udpPort + ")",
                    "FAIL",
                    "Socket error: " + ex.getMessage(),
                    true
            ));
        }
    }

    private static List<InetAddress> discoverBroadcastTargets() {
        Set<InetAddress> targets = new LinkedHashSet<>();
        try {
            targets.add(InetAddress.getByName("255.255.255.255"));
        } catch (IOException ignored) {
            // Literal IPv4 address always resolves
        }
        try {
            Enumeration<NetworkInterface> interfaces = NetworkInterface.getNetworkInterfaces();
            if (interfaces != null) {
                while (interfaces.hasMoreElements()) {
                    NetworkInterface ni = interfaces.nextElement();
                    if (!ni.isUp() || ni.isLoopback()) {
                        continue;
                    }
                    for (InterfaceAddress ia : ni.getInterfaceAddresses()) {
                        if (ia.getAddress() instanceof Inet4Address && ia.getBroadcast() != null) {
                            targets.add(ia.getBroadcast());
                        }
                    }
                }
            }
        } catch (SocketException ignored) {
            // Fallback to 255.255.255.255
        }
        return List.copyOf(targets);
    }

    private static void probeTcpHttpPort(
            String host,
            int httpPort,
            List<SummaryRow> summary,
            ProbeReportMetrics metrics
    ) {
        System.out.printf("%n[2a] TCP Socket Connect RTT (%s:%d — HTTP Server, expected OPEN)%n", host, httpPort);
        long t0 = System.nanoTime();
        try (Socket socket = new Socket()) {
            socket.connect(new InetSocketAddress(host, httpPort), 1500);
            double rttMs = (System.nanoTime() - t0) / 1_000_000.0;
            metrics.tcpHttpOpen = true;
            metrics.tcpHttpRttMs = rttMs;
            System.out.printf("    PASS: OPEN (TCP 3-way handshake RTT = %.2f ms)%n", rttMs);
            summary.add(new SummaryRow(
                    "2a",
                    "TCP Connect HTTP (" + host + ":" + httpPort + ")",
                    "PASS",
                    String.format(Locale.US, "OPEN (RTT = %.2f ms)", rttMs),
                    true
            ));
        } catch (IOException ex) {
            System.out.printf("    FAIL: CLOSED/UNREACHABLE (%s)%n", ex.getMessage());
            summary.add(new SummaryRow(
                    "2a",
                    "TCP Connect HTTP (" + host + ":" + httpPort + ")",
                    "FAIL",
                    "CLOSED/REFUSED (" + ex.getMessage() + ")",
                    true
            ));
        }
    }

    private static void probeTcpMysqlIsolation(
            String host,
            int mysqlPort,
            List<SummaryRow> summary,
            ProbeReportMetrics metrics
    ) {
        System.out.printf("%n[2b] TCP Socket Isolation Check (%s:%d — MySQL DB, expected CLOSED/REFUSED from LAN)%n",
                host, mysqlPort);
        long t0 = System.nanoTime();
        try (Socket socket = new Socket()) {
            socket.connect(new InetSocketAddress(host, mysqlPort), 1500);
            double rttMs = (System.nanoTime() - t0) / 1_000_000.0;
            if (isLoopbackHost(host)) {
                metrics.tcpMysqlIsolated = true;
                System.out.printf("    WARN: OPEN on local loopback (%.2f ms) — re-run with server LAN IP to confirm LAN isolation.%n",
                        rttMs);
                summary.add(new SummaryRow(
                        "2b",
                        "TCP MySQL Isolation (" + host + ":" + mysqlPort + ")",
                        "WARN",
                        String.format(Locale.US, "OPEN on loopback (%.2f ms); test LAN IP", rttMs),
                        true
                ));
            } else {
                metrics.tcpMysqlIsolated = false;
                System.out.printf("    FAIL: EXPOSED TO LAN! MySQL port %d accepted TCP connect (%.2f ms)%n",
                        mysqlPort, rttMs);
                summary.add(new SummaryRow(
                        "2b",
                        "TCP MySQL Isolation (" + host + ":" + mysqlPort + ")",
                        "FAIL",
                        "EXPOSED on LAN (" + String.format(Locale.US, "%.2f ms", rttMs) + ")",
                        true
                ));
            }
        } catch (IOException ex) {
            metrics.tcpMysqlIsolated = true;
            System.out.printf("    PASS: CLOSED/REFUSED (%s)%n", ex.getMessage());
            summary.add(new SummaryRow(
                    "2b",
                    "TCP MySQL Isolation (" + host + ":" + mysqlPort + ")",
                    "PASS",
                    "CLOSED/REFUSED (" + ex.getMessage() + ")",
                    true
            ));
        }
    }

    private static void probeClockSync(
            String host,
            int httpPort,
            SessionContext session,
            List<SummaryRow> summary,
            ProbeReportMetrics metrics
    ) {
        String url = "http://" + host + ":" + httpPort + "/api/v1/time";
        System.out.printf("%n[3] SNTP-Style Clock Synchronization (GET %s)%n", url);
        try {
            HttpRequest.Builder reqBuilder = HttpRequest.newBuilder()
                    .uri(URI.create(url))
                    .timeout(Duration.ofSeconds(3))
                    .GET();
            session.applyAuthHeaders(reqBuilder, false);

            long t0 = System.currentTimeMillis();
            long nanoStart = System.nanoTime();
            HttpResponse<String> res = session.client.send(reqBuilder.build(), HttpResponse.BodyHandlers.ofString());
            double preciseRttMs = (System.nanoTime() - nanoStart) / 1_000_000.0;
            long t1 = System.currentTimeMillis();
            long rttMs = t1 - t0;

            Optional<Long> parsedServerMs = extractServerEpochMillis(res.body(), res.headers());
            Optional<String> xsrfCookie = session.findCookieValue("XSRF-TOKEN");

            if (res.statusCode() == 200 && parsedServerMs.isPresent()) {
                long serverTimeMs = parsedServerMs.get();
                double offsetMs = serverTimeMs - (t0 + (rttMs / 2.0));

                metrics.clockT0 = t0;
                metrics.clockT1 = t1;
                metrics.clockRttMs = rttMs;
                metrics.clockPreciseRttMs = preciseRttMs;
                metrics.serverTimeMs = serverTimeMs;
                metrics.clockOffsetMs = offsetMs;

                System.out.printf("    HTTP %d | t0=%d | t1=%d | RTT=%d ms (%.2f ms) | serverTime=%d (%s)%n",
                        res.statusCode(), t0, t1, rttMs, preciseRttMs, serverTimeMs, Instant.ofEpochMilli(serverTimeMs));
                System.out.printf("    Clock Offset = serverTime - (t0 + RTT/2) = %+.2f ms | XSRF-TOKEN issued=%s%n",
                        offsetMs, xsrfCookie.isPresent());
                summary.add(new SummaryRow(
                        "3",
                        "SNTP Clock Sync (GET /api/v1/time)",
                        "PASS",
                        String.format(Locale.US, "RTT=%d ms (%.2f ms), offset=%+.1f ms", rttMs, preciseRttMs, offsetMs),
                        true
                ));
            } else {
                System.out.printf("    WARN: HTTP %d | RTT=%d ms | Body=%s%n",
                        res.statusCode(), rttMs, truncate(res.body(), 80));
                summary.add(new SummaryRow(
                        "3",
                        "SNTP Clock Sync (GET /api/v1/time)",
                        res.statusCode() == 200 ? "WARN" : "FAIL",
                        "HTTP " + res.statusCode() + " (RTT=" + rttMs + " ms)",
                        true
                ));
            }
        } catch (Exception ex) {
            System.out.println("    FAIL: " + ex.getMessage());
            summary.add(new SummaryRow(
                    "3",
                    "SNTP Clock Sync (GET /api/v1/time)",
                    "FAIL",
                    "Error: " + ex.getMessage(),
                    true
            ));
        }
    }

    private static void authenticateSession(
            String host,
            int httpPort,
            String username,
            String password,
            SessionContext session,
            List<SummaryRow> summary,
            ProbeReportMetrics metrics
    ) {
        String loginUrl = "http://" + host + ":" + httpPort + "/api/v1/auth/login";
        System.out.printf("%n[3b] Authenticated Session & CSRF Handshake (POST %s as '%s')%n", loginUrl, username);
        try {
            String jsonBody = "{\"username\":\"" + escapeJson(username) + "\","
                    + "\"password\":\"" + escapeJson(password) + "\"}";

            HttpRequest.Builder loginReq = HttpRequest.newBuilder()
                    .uri(URI.create(loginUrl))
                    .timeout(Duration.ofSeconds(5))
                    .header("Content-Type", "application/json")
                    .header("Accept", "application/json")
                    .POST(HttpRequest.BodyPublishers.ofString(jsonBody, StandardCharsets.UTF_8));
            session.applyAuthHeaders(loginReq, true);

            HttpResponse<String> res = session.client.send(loginReq.build(), HttpResponse.BodyHandlers.ofString());
            if (res.statusCode() != 200) {
                System.out.printf("    FAIL: Login returned HTTP %d -> %s%n",
                        res.statusCode(), truncate(res.body(), 100));
                summary.add(new SummaryRow(
                        "3b",
                        "Auth Login & CSRF Session (" + username + ")",
                        "FAIL",
                        "HTTP " + res.statusCode() + ": " + truncate(res.body(), 38),
                        true
                ));
                return;
            }

            // Touch /api/v1/auth/me to confirm session persistence & ensure XSRF-TOKEN cookie is populated
            HttpRequest.Builder meReq = HttpRequest.newBuilder()
                    .uri(URI.create("http://" + host + ":" + httpPort + "/api/v1/auth/me"))
                    .timeout(Duration.ofSeconds(5))
                    .GET();
            session.applyAuthHeaders(meReq, false);
            HttpResponse<String> meRes = session.client.send(meReq.build(), HttpResponse.BodyHandlers.ofString());

            Optional<String> sessionCookie = session.findCookieValue("LANSUBMIT_SESSION");
            Optional<String> xsrfCookie = session.findCookieValue("XSRF-TOKEN");
            String role = extractFirstGroup(ROLE_PATTERN, meRes.statusCode() == 200 ? meRes.body() : res.body())
                    .orElse("AUTHENTICATED");

            session.authenticatedRole = role;
            metrics.authenticated = meRes.statusCode() == 200 && sessionCookie.isPresent();
            metrics.authenticatedUser = username;
            metrics.authenticatedRole = role;

            boolean pass = meRes.statusCode() == 200 && sessionCookie.isPresent() && xsrfCookie.isPresent();
            System.out.printf("    %s: role=%s | LANSUBMIT_SESSION=%s | XSRF-TOKEN=%s%n",
                    pass ? "PASS" : "FAIL",
                    role,
                    sessionCookie.isPresent() ? "present" : "MISSING",
                    xsrfCookie.isPresent() ? "present" : "MISSING");

            summary.add(new SummaryRow(
                    "3b",
                    "Auth Login & CSRF Session (" + username + ")",
                    pass ? "PASS" : "FAIL",
                    "role=" + role + ", SESSION=" + sessionCookie.isPresent() + ", XSRF=" + xsrfCookie.isPresent(),
                    true
            ));
        } catch (Exception ex) {
            System.out.println("    FAIL: " + ex.getMessage());
            summary.add(new SummaryRow(
                    "3b",
                    "Auth Login & CSRF Session (" + username + ")",
                    "FAIL",
                    "Error: " + ex.getMessage(),
                    true
            ));
        }
    }

    private static void probeKeepAliveVsNewConnection(
            String host,
            int httpPort,
            SessionContext session,
            List<SummaryRow> summary,
            ProbeReportMetrics metrics
    ) {
        String path = "/api/v1/time";
        System.out.printf("%n[4] HTTP/1.1 Keep-Alive vs New-Connection Benchmark (%d requests each)%n",
                BENCHMARK_ITERATIONS);

        try {
            String rawCookieHeader = session.buildRawCookieHeader();

            // Warmup JIT & server dispatcher symmetrically before timing
            executePersistentKeepAliveBatch(host, httpPort, path, rawCookieHeader, 3);
            for (int w = 0; w < 3; w++) {
                executeSingleRawCloseRequest(host, httpPort, path, rawCookieHeader);
            }

            // Mode A: Single persistent TCP Socket reusing HTTP/1.1 Keep-Alive across all requests
            long kaStart = System.nanoTime();
            executePersistentKeepAliveBatch(host, httpPort, path, rawCookieHeader, BENCHMARK_ITERATIONS);
            double keepAliveTotalMs = (System.nanoTime() - kaStart) / 1_000_000.0;
            double keepAliveAvgMs = keepAliveTotalMs / BENCHMARK_ITERATIONS;

            // Mode B: Fresh TCP Socket per request with "Connection: close"
            long freshStart = System.nanoTime();
            for (int i = 0; i < BENCHMARK_ITERATIONS; i++) {
                executeSingleRawCloseRequest(host, httpPort, path, rawCookieHeader);
            }
            double freshTotalMs = (System.nanoTime() - freshStart) / 1_000_000.0;
            double freshAvgMs = freshTotalMs / BENCHMARK_ITERATIONS;

            double speedup = keepAliveTotalMs > 0.0 ? (freshTotalMs / keepAliveTotalMs) : 1.0;

            metrics.keepAliveTotalMs = keepAliveTotalMs;
            metrics.keepAliveAvgMs = keepAliveAvgMs;
            metrics.newConnTotalMs = freshTotalMs;
            metrics.newConnAvgMs = freshAvgMs;
            metrics.speedupFactor = speedup;

            System.out.printf("    Shared HTTP/1.1 Keep-Alive (%d reqs) : %7.2f ms total (%.2f ms/req)%n",
                    BENCHMARK_ITERATIONS, keepAliveTotalMs, keepAliveAvgMs);
            System.out.printf("    Fresh TCP Socket / Close   (%d reqs) : %7.2f ms total (%.2f ms/req)%n",
                    BENCHMARK_ITERATIONS, freshTotalMs, freshAvgMs);
            System.out.printf("    Connection Reuse Factor              : %.2fx (Keep-Alive vs New TCP)%n", speedup);

            summary.add(new SummaryRow(
                    "4",
                    "HTTP/1.1 Keep-Alive vs New-Conn (x" + BENCHMARK_ITERATIONS + ")",
                    "PASS",
                    String.format(Locale.US, "KA=%.2f ms vs New=%.2f ms (%.2fx)",
                            keepAliveTotalMs, freshTotalMs, speedup),
                    true
            ));
        } catch (Exception ex) {
            System.out.println("    FAIL: " + ex.getMessage());
            summary.add(new SummaryRow(
                    "4",
                    "HTTP/1.1 Keep-Alive vs New-Conn (x" + BENCHMARK_ITERATIONS + ")",
                    "FAIL",
                    "Error: " + ex.getMessage(),
                    true
            ));
        }
    }

    private static void executePersistentKeepAliveBatch(
            String host,
            int port,
            String path,
            String cookie,
            int iterations
    ) throws IOException {
        StringBuilder rawRequest = new StringBuilder(256);
        rawRequest.append("GET ").append(path).append(" HTTP/1.1\r\n");
        rawRequest.append("Host: ").append(host).append(':').append(port).append("\r\n");
        rawRequest.append("Accept: application/json\r\n");
        if (cookie != null && !cookie.isBlank()) {
            rawRequest.append("Cookie: ").append(cookie).append("\r\n");
        }
        rawRequest.append("Connection: keep-alive\r\n\r\n");
        byte[] requestBytes = rawRequest.toString().getBytes(StandardCharsets.US_ASCII);

        try (Socket socket = new Socket()) {
            socket.setTcpNoDelay(true);
            socket.setSoTimeout(3000);
            socket.connect(new InetSocketAddress(host, port), 2000);
            OutputStream out = socket.getOutputStream();
            BufferedInputStream in = new BufferedInputStream(socket.getInputStream(), 8192);

            for (int i = 0; i < iterations; i++) {
                out.write(requestBytes);
                out.flush();
                consumeSingleHttpResponse(in);
            }
        }
    }

    private static void consumeSingleHttpResponse(BufferedInputStream in) throws IOException {
        String statusLine = readAsciiLine(in);
        if (statusLine == null || !statusLine.startsWith("HTTP/1.1 ")) {
            throw new IOException("Invalid HTTP/1.1 response status line: " + statusLine);
        }
        int contentLength = -1;
        boolean chunked = false;
        String line;
        while ((line = readAsciiLine(in)) != null && !line.isEmpty()) {
            int colon = line.indexOf(':');
            if (colon > 0) {
                String name = line.substring(0, colon).trim().toLowerCase(Locale.ROOT);
                String val = line.substring(colon + 1).trim().toLowerCase(Locale.ROOT);
                if ("content-length".equals(name)) {
                    contentLength = Integer.parseInt(val);
                } else if ("transfer-encoding".equals(name) && val.contains("chunked")) {
                    chunked = true;
                }
            }
        }
        if (chunked) {
            while (true) {
                String chunkSizeLine = readAsciiLine(in);
                if (chunkSizeLine == null) {
                    throw new IOException("Unexpected EOF in chunked response");
                }
                int semi = chunkSizeLine.indexOf(';');
                String hex = (semi >= 0 ? chunkSizeLine.substring(0, semi) : chunkSizeLine).trim();
                int chunkSize = Integer.parseInt(hex, 16);
                if (chunkSize == 0) {
                    while ((line = readAsciiLine(in)) != null && !line.isEmpty()) {
                        // Drain optional trailers
                    }
                    break;
                }
                skipExactBytes(in, chunkSize);
                readAsciiLine(in); // trailing CRLF
            }
        } else if (contentLength > 0) {
            skipExactBytes(in, contentLength);
        }
    }

    private static String readAsciiLine(BufferedInputStream in) throws IOException {
        ByteArrayOutputStream buf = new ByteArrayOutputStream(64);
        int prev = -1;
        int cur;
        while ((cur = in.read()) != -1) {
            if (prev == '\r' && cur == '\n') {
                byte[] bytes = buf.toByteArray();
                return new String(bytes, 0, bytes.length - 1, StandardCharsets.US_ASCII);
            }
            buf.write(cur);
            prev = cur;
        }
        return buf.size() == 0 ? null : buf.toString(StandardCharsets.US_ASCII);
    }

    private static void skipExactBytes(BufferedInputStream in, int count) throws IOException {
        int remaining = count;
        byte[] scratch = new byte[Math.min(4096, Math.max(64, count))];
        while (remaining > 0) {
            int n = in.read(scratch, 0, Math.min(scratch.length, remaining));
            if (n < 0) {
                throw new IOException("Unexpected EOF reading response body");
            }
            remaining -= n;
        }
    }

    private static int executeSingleRawCloseRequest(
            String host,
            int port,
            String path,
            String cookie
    ) throws IOException {
        try (Socket socket = new Socket()) {
            socket.setTcpNoDelay(true);
            socket.setSoTimeout(3000);
            socket.connect(new InetSocketAddress(host, port), 2000);

            StringBuilder rawRequest = new StringBuilder(256);
            rawRequest.append("GET ").append(path).append(" HTTP/1.1\r\n");
            rawRequest.append("Host: ").append(host).append(':').append(port).append("\r\n");
            rawRequest.append("Accept: application/json\r\n");
            if (cookie != null && !cookie.isBlank()) {
                rawRequest.append("Cookie: ").append(cookie).append("\r\n");
            }
            rawRequest.append("Connection: close\r\n\r\n");

            OutputStream out = socket.getOutputStream();
            out.write(rawRequest.toString().getBytes(StandardCharsets.US_ASCII));
            out.flush();

            InputStream in = socket.getInputStream();
            ByteArrayOutputStream firstChunk = new ByteArrayOutputStream(64);
            byte[] buf = new byte[4096];
            int read;
            while ((read = in.read(buf)) != -1) {
                if (firstChunk.size() < 64) {
                    firstChunk.write(buf, 0, Math.min(read, 64 - firstChunk.size()));
                }
            }
            String statusLine = firstChunk.toString(StandardCharsets.US_ASCII);
            if (statusLine.startsWith("HTTP/1.1 ") && statusLine.length() >= 12) {
                try {
                    return Integer.parseInt(statusLine.substring(9, 12));
                } catch (NumberFormatException ignored) {
                    return -1;
                }
            }
            return -1;
        }
    }

    private static DiscoveredEndpoints resolveProtocolEndpoints(
            CliConfig config,
            SessionContext session,
            ProbeReportMetrics metrics
    ) {
        String downloadUrl = config.downloadUrl();
        String zipUrl = config.zipUrl();

        if (!metrics.authenticated && (session.manualCookie == null || session.manualCookie.isBlank())) {
            return new DiscoveredEndpoints(downloadUrl, zipUrl);
        }
        if (downloadUrl != null && !downloadUrl.isBlank() && zipUrl != null && !zipUrl.isBlank()) {
            return new DiscoveredEndpoints(downloadUrl, zipUrl);
        }

        String baseUrl = "http://" + config.host() + ":" + config.httpPort();
        Long assignmentId = config.assignmentId() != null
                ? config.assignmentId()
                : autoDiscoverAssignmentId(baseUrl, session);

        if (assignmentId == null) {
            return new DiscoveredEndpoints(downloadUrl, zipUrl);
        }

        if ((zipUrl == null || zipUrl.isBlank())
                && ("TEACHER".equalsIgnoreCase(session.authenticatedRole) || session.authenticatedRole.isEmpty())) {
            zipUrl = baseUrl + "/api/v1/assignments/" + assignmentId + "/export?type=files";
        }

        if (downloadUrl == null || downloadUrl.isBlank()) {
            downloadUrl = autoDiscoverOrStageDownloadUrl(baseUrl, assignmentId, session);
        }

        return new DiscoveredEndpoints(downloadUrl, zipUrl);
    }

    private static Long autoDiscoverAssignmentId(String baseUrl, SessionContext session) {
        try {
            Optional<String> classesJson = sendAuthenticatedGet(baseUrl + "/api/v1/classes", session);
            if (classesJson.isPresent()) {
                Optional<Long> classId = extractFirstNumericField(classesJson.get(), "classId", "id");
                if (classId.isPresent()) {
                    Optional<String> assignmentsJson = sendAuthenticatedGet(
                            baseUrl + "/api/v1/classes/" + classId.get() + "/assignments",
                            session
                    );
                    if (assignmentsJson.isPresent()) {
                        Optional<Long> aid = extractFirstNumericField(assignmentsJson.get(), "assignmentId", "id");
                        if (aid.isPresent()) {
                            return aid.get();
                        }
                    }
                }
            }
            Optional<String> fallback = sendAuthenticatedGet(baseUrl + "/api/v1/assignments/1", session);
            if (fallback.isPresent()) {
                return 1L;
            }
        } catch (Exception ignored) {
            // Best-effort discovery
        }
        return null;
    }

    private static String autoDiscoverOrStageDownloadUrl(
            String baseUrl,
            long assignmentId,
            SessionContext session
    ) {
        // 1. Check existing assignment prompt files on GET /api/v1/assignments/{id}
        Optional<String> detailJson = sendAuthenticatedGet(baseUrl + "/api/v1/assignments/" + assignmentId, session);
        if (detailJson.isPresent()) {
            Optional<Long> assignmentFileId = extractNestedFileId(
                    detailJson.get(),
                    "assignmentFileId",
                    "files",
                    "assignmentFiles"
            );
            if (assignmentFileId.isPresent()) {
                return baseUrl + "/api/v1/assignment-files/" + assignmentFileId.get() + "/download";
            }
        }

        // 2. Check existing submission files on GET /api/v1/assignments/{id}/submissions
        Optional<String> submissionsJson = sendAuthenticatedGet(
                baseUrl + "/api/v1/assignments/" + assignmentId + "/submissions",
                session
        );
        if (submissionsJson.isPresent()) {
            Optional<Long> submissionFileId = extractNestedFileId(
                    submissionsJson.get(),
                    "submissionFileId",
                    "files",
                    "submissionFiles"
            );
            if (submissionFileId.isPresent()) {
                return baseUrl + "/api/v1/submission-files/" + submissionFileId.get() + "/download";
            }
        }

        // 3. Fresh seed database fallback: if logged in as TEACHER, upload a tiny 2 KiB probe .md attachment
        if ("TEACHER".equalsIgnoreCase(session.authenticatedRole) && session.findCookieValue("XSRF-TOKEN").isPresent()) {
            for (String fieldName : List.of("files", "file")) {
                Optional<Long> uploadedId = tryUploadTemporaryAssignmentFile(baseUrl, assignmentId, fieldName, session);
                if (uploadedId.isPresent()) {
                    session.temporaryCleanupUrl = baseUrl + "/api/v1/assignments/"
                            + assignmentId + "/files/" + uploadedId.get();
                    return baseUrl + "/api/v1/assignment-files/" + uploadedId.get() + "/download";
                }
            }
        }
        return null;
    }

    private static Optional<Long> tryUploadTemporaryAssignmentFile(
            String baseUrl,
            long assignmentId,
            String fieldName,
            SessionContext session
    ) {
        try {
            String boundary = "----LanNetProbeBoundary" + UUID.randomUUID().toString().replace("-", "");
            StringBuilder mdContent = new StringBuilder(2048);
            mdContent.append("# NetworkProbeCli Temporary Protocol Verification File\n\n");
            for (int i = 1; i <= 32; i++) {
                mdContent.append("- Line ").append(i)
                        .append(": RFC 9110 ETag/304 & Byte-Range 206 verification payload.\n");
            }

            ByteArrayOutputStream multipart = new ByteArrayOutputStream(2560);
            String partHeader = "--" + boundary + "\r\n"
                    + "Content-Disposition: form-data; name=\"" + fieldName + "\"; filename=\"net-probe-verify.md\"\r\n"
                    + "Content-Type: text/markdown; charset=UTF-8\r\n\r\n";
            multipart.write(partHeader.getBytes(StandardCharsets.UTF_8));
            multipart.write(mdContent.toString().getBytes(StandardCharsets.UTF_8));
            multipart.write(("\r\n--" + boundary + "--\r\n").getBytes(StandardCharsets.UTF_8));

            HttpRequest.Builder req = HttpRequest.newBuilder()
                    .uri(URI.create(baseUrl + "/api/v1/assignments/" + assignmentId + "/files"))
                    .timeout(Duration.ofSeconds(5))
                    .header("Content-Type", "multipart/form-data; boundary=" + boundary)
                    .POST(HttpRequest.BodyPublishers.ofByteArray(multipart.toByteArray()));
            session.applyAuthHeaders(req, true);

            HttpResponse<String> res = session.client.send(req.build(), HttpResponse.BodyHandlers.ofString());
            if (res.statusCode() == 200 || res.statusCode() == 201) {
                return extractFirstNumericField(res.body(), "assignmentFileId", "fileId", "id");
            }
        } catch (Exception ignored) {
            // Optional staging only
        }
        return Optional.empty();
    }

    private static void cleanupTemporaryProbeFile(SessionContext session) {
        if (session.temporaryCleanupUrl == null) {
            return;
        }
        try {
            HttpRequest.Builder delReq = HttpRequest.newBuilder()
                    .uri(URI.create(session.temporaryCleanupUrl))
                    .timeout(Duration.ofSeconds(3))
                    .DELETE();
            session.applyAuthHeaders(delReq, true);
            session.client.send(delReq.build(), HttpResponse.BodyHandlers.discarding());
        } catch (Exception ignored) {
            // Best-effort cleanup
        }
    }

    private static Optional<String> sendAuthenticatedGet(String url, SessionContext session) {
        try {
            HttpRequest.Builder req = HttpRequest.newBuilder()
                    .uri(URI.create(url))
                    .timeout(Duration.ofSeconds(5))
                    .header("Accept", "application/json")
                    .GET();
            session.applyAuthHeaders(req, false);
            HttpResponse<String> res = session.client.send(req.build(), HttpResponse.BodyHandlers.ofString());
            if (res.statusCode() == 200 && res.body() != null && !res.body().isBlank()) {
                return Optional.of(res.body());
            }
        } catch (Exception ignored) {
            // Best-effort discovery
        }
        return Optional.empty();
    }

    private static void probeDownloadProtocols(
            String downloadUrl,
            boolean explicitlyRequested,
            SessionContext session,
            List<SummaryRow> summary,
            ProbeReportMetrics metrics
    ) {
        if (downloadUrl == null || downloadUrl.isBlank()) {
            summary.add(new SummaryRow(
                    "5a",
                    "HTTP ETag -> 304 & Range -> 206",
                    "SKIP",
                    "Pass --download-url=<url> (or upload 1 file + --auto-auth)",
                    false
            ));
            return;
        }

        System.out.printf("%n[5a] HTTP/1.1 File Download Protocol Checks — TC16 (%s)%n", downloadUrl);
        try {
            // Step 1: Full GET -> 200 OK + capture ETag & Accept-Ranges: bytes
            HttpResponse<byte[]> fullRes = session.client.send(
                    buildGetRequest(downloadUrl, session, null, null),
                    HttpResponse.BodyHandlers.ofByteArray()
            );
            String etag = fullRes.headers().firstValue("ETag").orElse(null);
            String acceptRanges = fullRes.headers().firstValue("Accept-Ranges").orElse("");
            String contentDisposition = fullRes.headers().firstValue("Content-Disposition").orElse("");
            String nosniff = fullRes.headers().firstValue("X-Content-Type-Options").orElse("");
            byte[] fullBody = fullRes.body();

            System.out.printf("    [1/3 Full GET] HTTP %d | bytes=%d | ETag=%s | Accept-Ranges=%s | nosniff=%s%n",
                    fullRes.statusCode(), fullBody.length, etag, acceptRanges, nosniff);
            if (!contentDisposition.isEmpty()) {
                System.out.printf("    [RFC 5987]     Content-Disposition: %s%n", contentDisposition);
            }

            if (fullRes.statusCode() != 200 || etag == null || etag.isBlank()
                    || !"bytes".equalsIgnoreCase(acceptRanges.trim())) {
                metrics.etag304Passed = false;
                metrics.range206Passed = false;
                summary.add(new SummaryRow(
                        "5a",
                        "HTTP Download ETag/Accept-Ranges",
                        "FAIL",
                        "HTTP " + fullRes.statusCode() + ", ETag=" + etag + ", Accept-Ranges=" + acceptRanges,
                        explicitlyRequested
                ));
                return;
            }

            // Step 2: Conditional GET with If-None-Match: <ETag> -> assert 304 Not Modified (0 bytes)
            HttpResponse<byte[]> notModifiedRes = session.client.send(
                    buildGetRequest(downloadUrl, session, "If-None-Match", etag),
                    HttpResponse.BodyHandlers.ofByteArray()
            );
            boolean pass304 = notModifiedRes.statusCode() == 304 && notModifiedRes.body().length == 0;
            metrics.etag304Passed = pass304;

            System.out.printf("    [2/3 If-None-Match: %s] -> HTTP %d (%d bytes) [%s]%n",
                    etag, notModifiedRes.statusCode(), notModifiedRes.body().length, pass304 ? "PASS" : "FAIL");
            summary.add(new SummaryRow(
                    "5a",
                    "HTTP ETag / If-None-Match -> 304",
                    pass304 ? "PASS" : "FAIL",
                    "HTTP " + notModifiedRes.statusCode() + ", body=" + notModifiedRes.body().length
                            + "B, ETag=" + truncate(etag, 20),
                    explicitlyRequested
            ));

            // Step 3: Partial GET with Range: bytes=0-63 -> assert 206 Partial Content + Content-Range + exact slice
            HttpResponse<byte[]> rangeRes = session.client.send(
                    buildGetRequest(downloadUrl, session, "Range", "bytes=0-63"),
                    HttpResponse.BodyHandlers.ofByteArray()
            );
            String contentRange = rangeRes.headers().firstValue("Content-Range").orElse("");
            int expectedSliceLen = Math.min(64, fullBody.length);
            boolean sliceMatches = fullBody.length == 0
                    || Arrays.equals(Arrays.copyOfRange(fullBody, 0, expectedSliceLen), rangeRes.body());
            boolean pass206 = rangeRes.statusCode() == 206
                    && contentRange.startsWith("bytes 0-")
                    && rangeRes.body().length == expectedSliceLen
                    && sliceMatches;
            metrics.range206Passed = pass206;

            System.out.printf("    [3/3 Range: bytes=0-63] -> HTTP %d | Content-Range: %s | slice=%dB (exactMatch=%s) [%s]%n",
                    rangeRes.statusCode(), contentRange, rangeRes.body().length, sliceMatches, pass206 ? "PASS" : "FAIL");
            summary.add(new SummaryRow(
                    "5b",
                    "HTTP Range: bytes=0-63 -> 206",
                    pass206 ? "PASS" : "FAIL",
                    "HTTP " + rangeRes.statusCode() + ", " + contentRange + " (" + rangeRes.body().length + "B)",
                    explicitlyRequested
            ));
        } catch (Exception ex) {
            metrics.etag304Passed = false;
            metrics.range206Passed = false;
            System.out.println("    FAIL: " + ex.getMessage());
            summary.add(new SummaryRow(
                    "5a",
                    "HTTP Download ETag/304 & Range/206",
                    "FAIL",
                    "Error: " + ex.getMessage(),
                    explicitlyRequested
            ));
        }
    }

    private static void probeZipChunkedExport(
            String zipUrl,
            boolean explicitlyRequested,
            SessionContext session,
            List<SummaryRow> summary,
            ProbeReportMetrics metrics
    ) {
        if (zipUrl == null || zipUrl.isBlank()) {
            summary.add(new SummaryRow(
                    "5c",
                    "ZIP Streaming Chunked Transfer",
                    "SKIP",
                    "Pass --zip-url=<url> or --auto-auth to verify TC16",
                    false
            ));
            return;
        }

        System.out.printf("%n[5b] HTTP/1.1 Streaming ZIP Export Chunked Verification — TC16 (%s)%n", zipUrl);
        try {
            URI uri = URI.create(zipUrl);
            RawChunkedResult result;
            if ("http".equalsIgnoreCase(uri.getScheme())) {
                result = verifyChunkedZipOverRawSocket(uri, session.buildRawCookieHeader());
            } else {
                result = verifyChunkedZipOverHttpClient(zipUrl, session);
            }

            metrics.zipChunkedPassed = (result.statusCode() == 200 && result.hasChunkedHeader() && result.hasPkMagic());
            metrics.zipChunkCount = result.chunkCount();
            metrics.zipTotalBytes = result.totalBytes();

            System.out.printf("    HTTP %d | Transfer-Encoding=%s | chunks=%d | streamed=%d bytes in %.2f ms | PK-magic=%s [%s]%n",
                    result.statusCode(),
                    result.transferEncodingValues(),
                    result.chunkCount(),
                    result.totalBytes(),
                    result.elapsedMs(),
                    result.hasPkMagic(),
                    metrics.zipChunkedPassed ? "PASS" : "FAIL");

            summary.add(new SummaryRow(
                    "5c",
                    "ZIP Streaming Chunked Transfer",
                    metrics.zipChunkedPassed ? "PASS" : "FAIL",
                    String.format(Locale.US, "HTTP %d, TE=%s, chunks=%d, %dB",
                            result.statusCode(), result.transferEncodingValues(), result.chunkCount(), result.totalBytes()),
                    explicitlyRequested
            ));
        } catch (Exception ex) {
            metrics.zipChunkedPassed = false;
            System.out.println("    FAIL: " + ex.getMessage());
            summary.add(new SummaryRow(
                    "5c",
                    "ZIP Streaming Chunked Transfer",
                    "FAIL",
                    "Error: " + ex.getMessage(),
                    explicitlyRequested
            ));
        }
    }

    /**
     * Inspects the raw HTTP/1.1 TCP wire response to verify {@code Transfer-Encoding: chunked}
     * directly on the socket and decodes RFC 9112 section 7.1 chunk frames.
     */
    private static RawChunkedResult verifyChunkedZipOverRawSocket(URI uri, String rawCookie) throws IOException {
        String host = uri.getHost();
        int port = uri.getPort() > 0 ? uri.getPort() : 80;
        String pathAndQuery = (uri.getRawPath() == null || uri.getRawPath().isEmpty()) ? "/" : uri.getRawPath();
        if (uri.getRawQuery() != null && !uri.getRawQuery().isEmpty()) {
            pathAndQuery += "?" + uri.getRawQuery();
        }

        long t0 = System.nanoTime();
        try (Socket socket = new Socket()) {
            socket.setTcpNoDelay(true);
            socket.setSoTimeout(10_000);
            socket.connect(new InetSocketAddress(host, port), 3000);

            StringBuilder req = new StringBuilder(256);
            req.append("GET ").append(pathAndQuery).append(" HTTP/1.1\r\n");
            req.append("Host: ").append(host).append(':').append(port).append("\r\n");
            req.append("Accept: application/zip, */*\r\n");
            if (rawCookie != null && !rawCookie.isBlank()) {
                req.append("Cookie: ").append(rawCookie).append("\r\n");
            }
            req.append("Connection: close\r\n\r\n");

            OutputStream out = socket.getOutputStream();
            out.write(req.toString().getBytes(StandardCharsets.US_ASCII));
            out.flush();

            InputStream in = socket.getInputStream();
            String statusLine = readAsciiLine(in);
            int statusCode = parseHttpStatusCode(statusLine);

            List<String> teValues = new ArrayList<>();
            boolean isChunked = false;
            while (true) {
                String line = readAsciiLine(in);
                if (line.isEmpty()) {
                    break;
                }
                int colon = line.indexOf(':');
                if (colon > 0) {
                    String name = line.substring(0, colon).trim();
                    String value = line.substring(colon + 1).trim();
                    if ("Transfer-Encoding".equalsIgnoreCase(name)) {
                        teValues.add(value);
                        if (value.toLowerCase(Locale.ROOT).contains("chunked")) {
                            isChunked = true;
                        }
                    }
                }
            }

            long totalBytes = 0L;
            int chunkCount = 0;
            int b0 = -1;
            int b1 = -1;

            if (isChunked) {
                byte[] skipBuf = new byte[16 * 1024];
                while (true) {
                    String sizeLine = readAsciiLine(in).trim();
                    int semi = sizeLine.indexOf(';');
                    String hexPart = (semi >= 0 ? sizeLine.substring(0, semi) : sizeLine).trim();
                    if (hexPart.isEmpty()) {
                        continue;
                    }
                    long chunkSize = Long.parseLong(hexPart, 16);
                    if (chunkSize == 0L) {
                        // Consume trailing CRLF / optional trailers
                        while (!readAsciiLine(in).isEmpty()) {
                            // discard trailer line
                        }
                        break;
                    }
                    chunkCount++;
                    long remaining = chunkSize;
                    while (remaining > 0) {
                        int toRead = (int) Math.min(skipBuf.length, remaining);
                        int read = in.read(skipBuf, 0, toRead);
                        if (read < 0) {
                            throw new EOFException("Unexpected EOF inside HTTP/1.1 chunk payload");
                        }
                        if (totalBytes == 0 && read >= 2) {
                            b0 = skipBuf[0] & 0xFF;
                            b1 = skipBuf[1] & 0xFF;
                        } else if (totalBytes == 0 && read == 1) {
                            b0 = skipBuf[0] & 0xFF;
                        } else if (totalBytes == 1 && b1 < 0 && read >= 1) {
                            b1 = skipBuf[0] & 0xFF;
                        }
                        totalBytes += read;
                        remaining -= read;
                    }
                    // Consume chunk-terminating CRLF
                    readAsciiLine(in);
                }
            } else {
                byte[] buf = new byte[16 * 1024];
                int read;
                while ((read = in.read(buf)) != -1) {
                    if (totalBytes == 0 && read >= 2) {
                        b0 = buf[0] & 0xFF;
                        b1 = buf[1] & 0xFF;
                    }
                    totalBytes += read;
                }
            }

            double elapsedMs = (System.nanoTime() - t0) / 1_000_000.0;
            boolean pkMagic = (b0 == 'P' && b1 == 'K');
            return new RawChunkedResult(statusCode, isChunked, teValues, chunkCount, totalBytes, pkMagic, elapsedMs);
        }
    }

    private static RawChunkedResult verifyChunkedZipOverHttpClient(
            String zipUrl,
            SessionContext session
    ) throws IOException, InterruptedException {
        long t0 = System.nanoTime();
        HttpResponse<InputStream> res = session.client.send(
                buildGetRequest(zipUrl, session, null, null),
                HttpResponse.BodyHandlers.ofInputStream()
        );
        long totalBytes = 0L;
        int b0 = -1;
        int b1 = -1;
        try (InputStream in = res.body()) {
            byte[] buf = new byte[16 * 1024];
            int read;
            while ((read = in.read(buf)) != -1) {
                if (totalBytes == 0 && read >= 2) {
                    b0 = buf[0] & 0xFF;
                    b1 = buf[1] & 0xFF;
                }
                totalBytes += read;
            }
        }
        double elapsedMs = (System.nanoTime() - t0) / 1_000_000.0;
        List<String> teValues = res.headers().allValues("Transfer-Encoding");
        boolean isChunked = teValues.stream().anyMatch(v -> v.toLowerCase(Locale.ROOT).contains("chunked"));
        return new RawChunkedResult(
                res.statusCode(),
                isChunked,
                teValues,
                isChunked ? 1 : 0,
                totalBytes,
                b0 == 'P' && b1 == 'K',
                elapsedMs
        );
    }

    private static String readAsciiLine(InputStream in) throws IOException {
        ByteArrayOutputStream line = new ByteArrayOutputStream(128);
        int prev = -1;
        int curr;
        while ((curr = in.read()) != -1) {
            if (curr == '\n') {
                byte[] bytes = line.toByteArray();
                int len = (prev == '\r' && bytes.length > 0) ? bytes.length - 1 : bytes.length;
                return new String(bytes, 0, len, StandardCharsets.US_ASCII);
            }
            line.write(curr);
            prev = curr;
        }
        if (line.size() == 0) {
            return "";
        }
        return line.toString(StandardCharsets.US_ASCII).replace("\r", "");
    }

    private static int parseHttpStatusCode(String statusLine) {
        if (statusLine != null && statusLine.startsWith("HTTP/1.") && statusLine.length() >= 12) {
            try {
                return Integer.parseInt(statusLine.substring(9, 12));
            } catch (NumberFormatException ignored) {
                return -1;
            }
        }
        return -1;
    }

    private static HttpRequest buildGetRequest(
            String url,
            SessionContext session,
            String extraHeaderName,
            String extraHeaderValue
    ) {
        HttpRequest.Builder builder = HttpRequest.newBuilder()
                .uri(URI.create(url))
                .timeout(Duration.ofSeconds(10))
                .GET();
        session.applyAuthHeaders(builder, false);
        if (extraHeaderName != null && extraHeaderValue != null) {
            builder.header(extraHeaderName, extraHeaderValue);
        }
        return builder.build();
    }

    private static Optional<Long> extractFirstNumericField(String json, String... fieldNames) {
        if (json == null || json.isBlank()) {
            return Optional.empty();
        }
        for (String field : fieldNames) {
            Pattern p = Pattern.compile("\"" + Pattern.quote(field) + "\"\\s*:\\s*(\\d+)");
            Matcher m = p.matcher(json);
            if (m.find()) {
                try {
                    return Optional.of(Long.parseLong(m.group(1)));
                } catch (NumberFormatException ignored) {
                    // Try next match
                }
            }
        }
        return Optional.empty();
    }

    private static Optional<Long> extractNestedFileId(
            String json,
            String explicitFileIdField,
            String... arrayFieldNames
    ) {
        Optional<Long> direct = extractFirstNumericField(json, explicitFileIdField, "fileId");
        if (direct.isPresent()) {
            return direct;
        }
        for (String arrayName : arrayFieldNames) {
            Pattern arrayPattern = Pattern.compile(
                    "\"" + Pattern.quote(arrayName) + "\"\\s*:\\s*\\[([^\\]]+)\\]"
            );
            Matcher m = arrayPattern.matcher(json);
            while (m.find()) {
                Optional<Long> nestedId = extractFirstNumericField(
                        m.group(1),
                        explicitFileIdField,
                        "fileId",
                        "id"
                );
                if (nestedId.isPresent()) {
                    return nestedId;
                }
            }
        }
        return Optional.empty();
    }

    private static Optional<String> extractFirstGroup(Pattern pattern, String input) {
        if (input == null) {
            return Optional.empty();
        }
        Matcher m = pattern.matcher(input);
        return m.find() ? Optional.ofNullable(m.group(1)) : Optional.empty();
    }

    private static Optional<Long> extractServerEpochMillis(String body, HttpHeaders headers) {
        if (body != null && !body.isBlank()) {
            Matcher epochMatcher = EPOCH_MS_PATTERN.matcher(body);
            if (epochMatcher.find()) {
                try {
                    return Optional.of(Long.parseLong(epochMatcher.group(1)));
                } catch (NumberFormatException ignored) {
                    // Continue to ISO-8601 extraction
                }
            }

            Matcher namedIso = ISO_TIME_NAMED_PATTERN.matcher(body);
            while (namedIso.find()) {
                Optional<Long> parsed = parseIsoInstantMillis(namedIso.group(1));
                if (parsed.isPresent()) {
                    return parsed;
                }
            }

            Matcher anyIso = ANY_ISO_PATTERN.matcher(body);
            while (anyIso.find()) {
                Optional<Long> parsed = parseIsoInstantMillis(anyIso.group(1));
                if (parsed.isPresent()) {
                    return parsed;
                }
            }
        }

        if (headers != null) {
            Optional<String> dateHeader = headers.firstValue("Date");
            if (dateHeader.isPresent()) {
                try {
                    ZonedDateTime zdt = ZonedDateTime.parse(dateHeader.get(), DateTimeFormatter.RFC_1123_DATE_TIME);
                    return Optional.of(zdt.toInstant().toEpochMilli());
                } catch (Exception ignored) {
                    return Optional.empty();
                }
            }
        }
        return Optional.empty();
    }

    private static Optional<Long> parseIsoInstantMillis(String text) {
        try {
            return Optional.of(Instant.parse(text).toEpochMilli());
        } catch (Exception ignored) {
            try {
                return Optional.of(OffsetDateTime.parse(text).toInstant().toEpochMilli());
            } catch (Exception ignoredAgain) {
                return Optional.empty();
            }
        }
    }

    private static void writeJsonReport(
            Path outputPath,
            CliConfig config,
            ProbeReportMetrics m,
            List<SummaryRow> summary,
            boolean allExecutedPassed
    ) throws IOException {
        Path parent = outputPath.toAbsolutePath().getParent();
        if (parent != null) {
            Files.createDirectories(parent);
        }

        StringBuilder sb = new StringBuilder(2048);
        sb.append("{\n");
        sb.append("  \"timestamp\": \"").append(Instant.now()).append("\",\n");
        sb.append("  \"javaVersion\": ").append(Runtime.version().feature()).append(",\n");
        sb.append("  \"allPassed\": ").append(allExecutedPassed).append(",\n");
        sb.append("  \"target\": {\n");
        sb.append("    \"host\": \"").append(escapeJson(config.host())).append("\",\n");
        sb.append("    \"httpPort\": ").append(config.httpPort()).append(",\n");
        sb.append("    \"udpPort\": ").append(config.udpPort()).append(",\n");
        sb.append("    \"authenticated\": ").append(m.authenticated).append(",\n");
        sb.append("    \"authenticatedUser\": \"").append(escapeJson(m.authenticatedUser)).append("\",\n");
        sb.append("    \"authenticatedRole\": \"").append(escapeJson(m.authenticatedRole)).append("\"\n");
        sb.append("  },\n");
        sb.append("  \"udpDiscovery\": {\n");
        sb.append("    \"reachable\": ").append(m.udpReachable).append(",\n");
        sb.append("    \"latencyMs\": ").append(formatJsonDouble(m.udpLatencyMs)).append(",\n");
        sb.append("    \"responderIp\": \"").append(escapeJson(m.udpResponderIp)).append("\",\n");
        sb.append("    \"payload\": \"").append(escapeJson(m.udpPayload)).append("\"\n");
        sb.append("  },\n");
        sb.append("  \"tcpSockets\": {\n");
        sb.append("    \"httpPortOpen\": ").append(m.tcpHttpOpen).append(",\n");
        sb.append("    \"httpConnectRttMs\": ").append(formatJsonDouble(m.tcpHttpRttMs)).append(",\n");
        sb.append("    \"mysql3306Isolated\": ").append(m.tcpMysqlIsolated).append("\n");
        sb.append("  },\n");
        sb.append("  \"clockSync\": {\n");
        sb.append("    \"t0EpochMs\": ").append(m.clockT0).append(",\n");
        sb.append("    \"t1EpochMs\": ").append(m.clockT1).append(",\n");
        sb.append("    \"rttMs\": ").append(m.clockRttMs).append(",\n");
        sb.append("    \"preciseRttMs\": ").append(formatJsonDouble(m.clockPreciseRttMs)).append(",\n");
        sb.append("    \"serverTimeEpochMs\": ").append(m.serverTimeMs).append(",\n");
        sb.append("    \"offsetMs\": ").append(formatJsonDouble(m.clockOffsetMs)).append("\n");
        sb.append("  },\n");
        sb.append("  \"keepAliveBenchmark\": {\n");
        sb.append("    \"iterations\": ").append(BENCHMARK_ITERATIONS).append(",\n");
        sb.append("    \"keepAliveTotalMs\": ").append(formatJsonDouble(m.keepAliveTotalMs)).append(",\n");
        sb.append("    \"keepAliveAvgMs\": ").append(formatJsonDouble(m.keepAliveAvgMs)).append(",\n");
        sb.append("    \"newConnectionTotalMs\": ").append(formatJsonDouble(m.newConnTotalMs)).append(",\n");
        sb.append("    \"newConnectionAvgMs\": ").append(formatJsonDouble(m.newConnAvgMs)).append(",\n");
        sb.append("    \"speedupFactor\": ").append(formatJsonDouble(m.speedupFactor)).append("\n");
        sb.append("  },\n");
        sb.append("  \"httpProtocolChecks\": {\n");
        sb.append("    \"etag304Passed\": ").append(m.etag304Passed).append(",\n");
        sb.append("    \"range206Passed\": ").append(m.range206Passed).append(",\n");
        sb.append("    \"zipChunkedPassed\": ").append(m.zipChunkedPassed).append(",\n");
        sb.append("    \"zipChunkCount\": ").append(m.zipChunkCount).append(",\n");
        sb.append("    \"zipTotalBytes\": ").append(m.zipTotalBytes).append("\n");
        sb.append("  },\n");
        sb.append("  \"summary\": [\n");
        for (int i = 0; i < summary.size(); i++) {
            SummaryRow row = summary.get(i);
            sb.append("    {\"id\": \"").append(escapeJson(row.id())).append("\", ")
                    .append("\"check\": \"").append(escapeJson(row.checkName())).append("\", ")
                    .append("\"status\": \"").append(escapeJson(row.status())).append("\", ")
                    .append("\"details\": \"").append(escapeJson(row.details())).append("\"}");
            if (i + 1 < summary.size()) {
                sb.append(',');
            }
            sb.append('\n');
        }
        sb.append("  ]\n");
        sb.append("}\n");

        Files.writeString(outputPath, sb.toString(), StandardCharsets.UTF_8);
    }

    private static String formatJsonDouble(double val) {
        if (Double.isNaN(val) || Double.isInfinite(val)) {
            return "null";
        }
        return String.format(Locale.US, "%.3f", val);
    }

    private static String escapeJson(String input) {
        if (input == null) {
            return "";
        }
        StringBuilder sb = new StringBuilder(input.length() + 16);
        for (int i = 0; i < input.length(); i++) {
            char c = input.charAt(i);
            switch (c) {
                case '"' -> sb.append("\\\"");
                case '\\' -> sb.append("\\\\");
                case '\b' -> sb.append("\\b");
                case '\f' -> sb.append("\\f");
                case '\n' -> sb.append("\\n");
                case '\r' -> sb.append("\\r");
                case '\t' -> sb.append("\\t");
                default -> {
                    if (c < 0x20) {
                        sb.append(String.format(Locale.US, "\\u%04x", (int) c));
                    } else {
                        sb.append(c);
                    }
                }
            }
        }
        return sb.toString();
    }

    private static boolean isLoopbackHost(String host) {
        if (host == null) {
            return false;
        }
        String normalized = host.trim().toLowerCase(Locale.ROOT);
        return "127.0.0.1".equals(normalized)
                || "localhost".equals(normalized)
                || "::1".equals(normalized)
                || "[::1]".equals(normalized);
    }

    private static String formatAddresses(List<InetAddress> addresses) {
        List<String> list = new ArrayList<>(addresses.size());
        for (InetAddress addr : addresses) {
            list.add(addr.getHostAddress());
        }
        return list.toString();
    }

    private static String truncate(String value, int maxLen) {
        if (value == null) {
            return "";
        }
        String singleLine = value.replace('\n', ' ').replace('\r', ' ').trim();
        if (singleLine.length() <= maxLen) {
            return singleLine;
        }
        return singleLine.substring(0, maxLen - 3) + "...";
    }

    private static void sleepQuietly(long millis) {
        try {
            Thread.sleep(millis);
        } catch (InterruptedException ex) {
            Thread.currentThread().interrupt();
        }
    }

    private static void printSummaryTable(List<SummaryRow> rows) {
        String border = "+----+-----------------------------------------+--------+------------------------------------------------------+";
        System.out.println();
        System.out.println(border);
        System.out.printf("| %-2s | %-39s | %-6s | %-52s |%n",
                "#", "Protocol / Network Check", "Status", "Measured Result / Details");
        System.out.println(border);
        for (SummaryRow row : rows) {
            System.out.printf("| %-2s | %-39s | %-6s | %-52s |%n",
                    truncate(row.id(), 2),
                    truncate(row.checkName(), 39),
                    truncate(row.status(), 6),
                    truncate(row.details(), 52));
        }
        System.out.println(border);
    }
}
