import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.DatagramPacket;
import java.net.DatagramSocket;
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
import java.time.Duration;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.time.ZonedDateTime;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.Enumeration;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Optional;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * NetworkProbeCli — Pure Java 25 cross-platform LAN & HTTP/1.1 protocol diagnostic tool
 * (runs standalone on Windows & macOS with zero external dependencies).
 *
 * Usage:
 *   javac tools/net-probe/NetworkProbeCli.java
 *   java -cp tools/net-probe NetworkProbeCli [host] [httpPort] [udpPort] \
 *        [--download-url=<url>] [--zip-url=<url>] [--cookie=<cookie>]
 */
public class NetworkProbeCli {

    private static final String MAGIC = "DISCOVER_ASSIGNMENT_LAN";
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

    private record CliConfig(
            String host,
            int httpPort,
            int udpPort,
            String downloadUrl,
            String zipUrl,
            String cookie,
            boolean showHelp
    ) {
    }

    private record SummaryRow(
            String id,
            String checkName,
            String status,
            String details
    ) {
    }

    public static void main(String[] args) throws Exception {
        CliConfig config = parseArgs(args);
        if (config.showHelp()) {
            printUsage();
            return;
        }

        System.out.println("========================================================================================");
        System.out.println("  NetworkProbeCli — Assignment LAN Protocol & Socket Diagnostic Suite (Java "
                + Runtime.version().feature() + ")");
        System.out.printf("  Target Host: %s | HTTP Port: %d | UDP Discovery Port: %d%n",
                config.host(), config.httpPort(), config.udpPort());
        System.out.println("========================================================================================");

        List<SummaryRow> summary = new ArrayList<>();

        probeUdpDiscovery(config.udpPort(), summary);
        probeTcpHttpPort(config.host(), config.httpPort(), summary);
        probeTcpMysqlIsolation(config.host(), 3306, summary);
        probeClockSync(config.host(), config.httpPort(), config.cookie(), summary);
        probeKeepAliveVsNewConnection(config.host(), config.httpPort(), config.cookie(), summary);
        probeOptionalDownloadProtocols(config.downloadUrl(), config.cookie(), summary);
        probeOptionalZipChunked(config.zipUrl(), config.cookie(), summary);

        printSummaryTable(summary);
    }

    private static CliConfig parseArgs(String[] args) {
        List<String> positional = new ArrayList<>();
        String downloadUrl = null;
        String zipUrl = null;
        String cookie = null;
        boolean showHelp = false;

        for (int i = 0; i < args.length; i++) {
            String arg = args[i];
            if ("--help".equals(arg) || "-h".equals(arg)) {
                showHelp = true;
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
            } else if (!arg.startsWith("--")) {
                positional.add(arg);
            }
        }

        String host = positional.size() > 0 ? positional.get(0) : "127.0.0.1";
        int httpPort = positional.size() > 1 ? Integer.parseInt(positional.get(1)) : 8080;
        int udpPort = positional.size() > 2 ? Integer.parseInt(positional.get(2)) : 8081;

        return new CliConfig(host, httpPort, udpPort, downloadUrl, zipUrl, cookie, showHelp);
    }

    private static void printUsage() {
        System.out.println("Usage:");
        System.out.println("  java -cp tools/net-probe NetworkProbeCli [host] [httpPort] [udpPort] \\");
        System.out.println("       [--download-url=<url>] [--zip-url=<url>] [--cookie=<cookie>]");
        System.out.println();
        System.out.println("Examples:");
        System.out.println("  java -cp tools/net-probe NetworkProbeCli 192.168.1.10 8080 8081");
        System.out.println("  java -cp tools/net-probe NetworkProbeCli 192.168.1.10 8080 8081 \\");
        System.out.println("       --download-url=http://192.168.1.10:8080/api/v1/submissions/files/1/download \\");
        System.out.println("       --zip-url=http://192.168.1.10:8080/api/v1/assignments/1/submissions/export-zip \\");
        System.out.println("       --cookie=\"JSESSIONID=ABCDEF123456\"");
    }

    private static void probeUdpDiscovery(int udpPort, List<SummaryRow> summary) {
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
                    System.out.printf("    PASS (attempt %d/%d, %.2f ms) from %s -> %s%n",
                            attempt, totalAttempts, latencyMs, responderIp, json);
                    summary.add(new SummaryRow(
                            "1",
                            "UDP Broadcast Discovery (:" + udpPort + ")",
                            "PASS",
                            String.format(Locale.US, "%.2f ms from %s %s", latencyMs, responderIp, truncate(json, 44))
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
                    "Timeout after 1 + 3 retries (check UDP firewall / AP isolation)"
            ));
        } catch (IOException ex) {
            System.out.println("    ERROR: " + ex.getMessage());
            summary.add(new SummaryRow(
                    "1",
                    "UDP Broadcast Discovery (:" + udpPort + ")",
                    "FAIL",
                    "Socket error: " + ex.getMessage()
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

    private static void probeTcpHttpPort(String host, int httpPort, List<SummaryRow> summary) {
        System.out.printf("%n[2a] TCP Socket Connect RTT (%s:%d — HTTP Server, expected OPEN)%n", host, httpPort);
        long t0 = System.nanoTime();
        try (Socket socket = new Socket()) {
            socket.connect(new InetSocketAddress(host, httpPort), 1500);
            double rttMs = (System.nanoTime() - t0) / 1_000_000.0;
            System.out.printf("    PASS: OPEN (TCP 3-way handshake RTT = %.2f ms)%n", rttMs);
            summary.add(new SummaryRow(
                    "2a",
                    "TCP Connect HTTP (" + host + ":" + httpPort + ")",
                    "PASS",
                    String.format(Locale.US, "OPEN (RTT = %.2f ms)", rttMs)
            ));
        } catch (IOException ex) {
            System.out.printf("    FAIL: CLOSED/UNREACHABLE (%s)%n", ex.getMessage());
            summary.add(new SummaryRow(
                    "2a",
                    "TCP Connect HTTP (" + host + ":" + httpPort + ")",
                    "FAIL",
                    "CLOSED/REFUSED (" + ex.getMessage() + ")"
            ));
        }
    }

    private static void probeTcpMysqlIsolation(String host, int mysqlPort, List<SummaryRow> summary) {
        System.out.printf("%n[2b] TCP Socket Isolation Check (%s:%d — MySQL DB, expected CLOSED/REFUSED from LAN)%n",
                host, mysqlPort);
        long t0 = System.nanoTime();
        try (Socket socket = new Socket()) {
            socket.connect(new InetSocketAddress(host, mysqlPort), 1500);
            double rttMs = (System.nanoTime() - t0) / 1_000_000.0;
            if (isLoopbackHost(host)) {
                System.out.printf("    WARN: OPEN on local loopback (%.2f ms) — re-run with server LAN IP to confirm LAN isolation.%n",
                        rttMs);
                summary.add(new SummaryRow(
                        "2b",
                        "TCP MySQL Isolation (" + host + ":" + mysqlPort + ")",
                        "WARN",
                        String.format(Locale.US, "OPEN on loopback (%.2f ms); test LAN IP", rttMs)
                ));
            } else {
                System.out.printf("    FAIL: EXPOSED TO LAN! MySQL port %d accepted TCP connect (%.2f ms)%n",
                        mysqlPort, rttMs);
                summary.add(new SummaryRow(
                        "2b",
                        "TCP MySQL Isolation (" + host + ":" + mysqlPort + ")",
                        "FAIL",
                        "EXPOSED on LAN (" + String.format(Locale.US, "%.2f ms", rttMs) + ")"
                ));
            }
        } catch (IOException ex) {
            System.out.printf("    PASS: CLOSED/REFUSED (%s)%n", ex.getMessage());
            summary.add(new SummaryRow(
                    "2b",
                    "TCP MySQL Isolation (" + host + ":" + mysqlPort + ")",
                    "PASS",
                    "CLOSED/REFUSED (" + ex.getMessage() + ")"
            ));
        }
    }

    private static void probeClockSync(
            String host,
            int httpPort,
            String cookie,
            List<SummaryRow> summary
    ) {
        String url = "http://" + host + ":" + httpPort + "/api/v1/time";
        System.out.printf("%n[3] SNTP-Style Clock Synchronization (GET %s)%n", url);
        try {
            HttpClient client = HttpClient.newBuilder()
                    .version(HttpClient.Version.HTTP_1_1)
                    .connectTimeout(Duration.ofSeconds(3))
                    .build();
            HttpRequest.Builder reqBuilder = HttpRequest.newBuilder()
                    .uri(URI.create(url))
                    .timeout(Duration.ofSeconds(3))
                    .GET();
            if (cookie != null && !cookie.isBlank()) {
                reqBuilder.header("Cookie", cookie);
            }

            long t0 = System.currentTimeMillis();
            long nanoStart = System.nanoTime();
            HttpResponse<String> res = client.send(reqBuilder.build(), HttpResponse.BodyHandlers.ofString());
            double preciseRttMs = (System.nanoTime() - nanoStart) / 1_000_000.0;
            long t1 = System.currentTimeMillis();
            long rttMs = t1 - t0;

            Optional<Long> parsedServerMs = extractServerEpochMillis(res.body(), res.headers());
            if (res.statusCode() == 200 && parsedServerMs.isPresent()) {
                long serverTimeMs = parsedServerMs.get();
                double offsetMs = serverTimeMs - (t0 + (rttMs / 2.0));
                System.out.printf("    HTTP %d | t0=%d | t1=%d | RTT=%d ms (%.2f ms) | serverTime=%d (%s)%n",
                        res.statusCode(), t0, t1, rttMs, preciseRttMs, serverTimeMs, Instant.ofEpochMilli(serverTimeMs));
                System.out.printf("    Clock Offset = serverTime - (t0 + RTT/2) = %+.2f ms%n", offsetMs);
                summary.add(new SummaryRow(
                        "3",
                        "SNTP Clock Sync (GET /api/v1/time)",
                        "PASS",
                        String.format(Locale.US, "RTT=%d ms (%.2f ms), offset=%+.1f ms", rttMs, preciseRttMs, offsetMs)
                ));
            } else {
                System.out.printf("    WARN: HTTP %d | RTT=%d ms | Body=%s%n",
                        res.statusCode(), rttMs, truncate(res.body(), 80));
                summary.add(new SummaryRow(
                        "3",
                        "SNTP Clock Sync (GET /api/v1/time)",
                        res.statusCode() == 200 ? "WARN" : "FAIL",
                        "HTTP " + res.statusCode() + " (RTT=" + rttMs + " ms)"
                ));
            }
        } catch (Exception ex) {
            System.out.println("    FAIL: " + ex.getMessage());
            summary.add(new SummaryRow(
                    "3",
                    "SNTP Clock Sync (GET /api/v1/time)",
                    "FAIL",
                    "Error: " + ex.getMessage()
            ));
        }
    }

    private static void probeKeepAliveVsNewConnection(
            String host,
            int httpPort,
            String cookie,
            List<SummaryRow> summary
    ) {
        String path = "/api/v1/time";
        String url = "http://" + host + ":" + httpPort + path;
        System.out.printf("%n[4] HTTP/1.1 Keep-Alive vs New-Connection Benchmark (%d requests each)%n",
                BENCHMARK_ITERATIONS);

        try {
            // Mode A: Shared persistent HTTP/1.1 Keep-Alive connection
            HttpClient keepAliveClient = HttpClient.newBuilder()
                    .version(HttpClient.Version.HTTP_1_1)
                    .connectTimeout(Duration.ofSeconds(3))
                    .build();
            HttpRequest.Builder reqBuilder = HttpRequest.newBuilder()
                    .uri(URI.create(url))
                    .timeout(Duration.ofSeconds(3))
                    .GET();
            if (cookie != null && !cookie.isBlank()) {
                reqBuilder.header("Cookie", cookie);
            }
            HttpRequest keepAliveReq = reqBuilder.build();

            long kaStart = System.nanoTime();
            for (int i = 0; i < BENCHMARK_ITERATIONS; i++) {
                keepAliveClient.send(keepAliveReq, HttpResponse.BodyHandlers.ofString());
            }
            double keepAliveTotalMs = (System.nanoTime() - kaStart) / 1_000_000.0;
            double keepAliveAvgMs = keepAliveTotalMs / BENCHMARK_ITERATIONS;

            // Mode B: Fresh TCP Socket per request with "Connection: close"
            long freshStart = System.nanoTime();
            for (int i = 0; i < BENCHMARK_ITERATIONS; i++) {
                executeSingleRawCloseRequest(host, httpPort, path, cookie);
            }
            double freshTotalMs = (System.nanoTime() - freshStart) / 1_000_000.0;
            double freshAvgMs = freshTotalMs / BENCHMARK_ITERATIONS;

            double speedup = keepAliveTotalMs > 0.0 ? (freshTotalMs / keepAliveTotalMs) : 1.0;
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
                            keepAliveTotalMs, freshTotalMs, speedup)
            ));
        } catch (Exception ex) {
            System.out.println("    FAIL: " + ex.getMessage());
            summary.add(new SummaryRow(
                    "4",
                    "HTTP/1.1 Keep-Alive vs New-Conn (x" + BENCHMARK_ITERATIONS + ")",
                    "FAIL",
                    "Error: " + ex.getMessage()
            ));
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
            ByteArrayOutputStream firstChunk = new ByteArrayOutputStream(256);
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

    private static void probeOptionalDownloadProtocols(
            String downloadUrl,
            String cookie,
            List<SummaryRow> summary
    ) {
        if (downloadUrl == null || downloadUrl.isBlank()) {
            summary.add(new SummaryRow(
                    "5a",
                    "HTTP ETag -> 304 & Range -> 206",
                    "SKIP",
                    "Pass --download-url=<url> to verify TC16/TC17"
            ));
            return;
        }

        System.out.printf("%n[5a] HTTP File Download Protocol Checks (%s)%n", downloadUrl);
        try {
            HttpClient client = HttpClient.newBuilder()
                    .version(HttpClient.Version.HTTP_1_1)
                    .connectTimeout(Duration.ofSeconds(5))
                    .build();

            // Step 1: Full GET -> verify 200, ETag, Accept-Ranges, Content-Disposition, nosniff
            HttpResponse<byte[]> fullRes = client.send(
                    buildGetRequest(downloadUrl, cookie, null, null),
                    HttpResponse.BodyHandlers.ofByteArray()
            );
            String etag = fullRes.headers().firstValue("ETag").orElse(null);
            String acceptRanges = fullRes.headers().firstValue("Accept-Ranges").orElse("");
            String contentDisposition = fullRes.headers().firstValue("Content-Disposition").orElse("");
            String nosniff = fullRes.headers().firstValue("X-Content-Type-Options").orElse("");

            System.out.printf("    [Full GET] HTTP %d | bytes=%d | ETag=%s | Accept-Ranges=%s | nosniff=%s%n",
                    fullRes.statusCode(), fullRes.body().length, etag, acceptRanges, nosniff);
            if (!contentDisposition.isEmpty()) {
                System.out.printf("    [RFC 5987] Content-Disposition: %s%n", contentDisposition);
            }

            if (fullRes.statusCode() != 200 || etag == null || etag.isBlank()) {
                summary.add(new SummaryRow(
                        "5a",
                        "HTTP Download ETag/Headers",
                        "FAIL",
                        "HTTP " + fullRes.statusCode() + ", ETag=" + etag
                ));
                return;
            }

            // Step 2: Conditional GET with If-None-Match -> expect 304 Not Modified (0 bytes)
            HttpResponse<byte[]> notModifiedRes = client.send(
                    buildGetRequest(downloadUrl, cookie, "If-None-Match", etag),
                    HttpResponse.BodyHandlers.ofByteArray()
            );
            boolean pass304 = notModifiedRes.statusCode() == 304 && notModifiedRes.body().length == 0;
            System.out.printf("    [If-None-Match: %s] -> HTTP %d (%d bytes) [%s]%n",
                    etag, notModifiedRes.statusCode(), notModifiedRes.body().length, pass304 ? "PASS" : "FAIL");
            summary.add(new SummaryRow(
                    "5a",
                    "HTTP ETag / If-None-Match -> 304",
                    pass304 ? "PASS" : "FAIL",
                    "HTTP " + notModifiedRes.statusCode() + ", body=" + notModifiedRes.body().length + "B, ETag=" + truncate(etag, 22)
            ));

            // Step 3: Partial GET with Range: bytes=0-63 -> expect 206 Partial Content
            HttpResponse<byte[]> rangeRes = client.send(
                    buildGetRequest(downloadUrl, cookie, "Range", "bytes=0-63"),
                    HttpResponse.BodyHandlers.ofByteArray()
            );
            String contentRange = rangeRes.headers().firstValue("Content-Range").orElse("");
            boolean pass206 = rangeRes.statusCode() == 206
                    && contentRange.startsWith("bytes 0-")
                    && rangeRes.body().length > 0
                    && rangeRes.body().length <= 64;
            System.out.printf("    [Range: bytes=0-63] -> HTTP %d | Content-Range: %s | slice=%d bytes [%s]%n",
                    rangeRes.statusCode(), contentRange, rangeRes.body().length, pass206 ? "PASS" : "FAIL");
            summary.add(new SummaryRow(
                    "5b",
                    "HTTP Range: bytes=0-63 -> 206",
                    pass206 ? "PASS" : "FAIL",
                    "HTTP " + rangeRes.statusCode() + ", " + contentRange + " (" + rangeRes.body().length + "B)"
            ));
        } catch (Exception ex) {
            System.out.println("    FAIL: " + ex.getMessage());
            summary.add(new SummaryRow(
                    "5a",
                    "HTTP Download ETag/304 & Range/206",
                    "FAIL",
                    "Error: " + ex.getMessage()
            ));
        }
    }

    private static void probeOptionalZipChunked(
            String zipUrl,
            String cookie,
            List<SummaryRow> summary
    ) {
        if (zipUrl == null || zipUrl.isBlank()) {
            summary.add(new SummaryRow(
                    "5c",
                    "ZIP Streaming Chunked Transfer",
                    "SKIP",
                    "Pass --zip-url=<url> to verify TC18"
            ));
            return;
        }

        System.out.printf("%n[5b] HTTP Chunked ZIP Export Streaming Check (%s)%n", zipUrl);
        try {
            HttpClient client = HttpClient.newBuilder()
                    .version(HttpClient.Version.HTTP_1_1)
                    .connectTimeout(Duration.ofSeconds(5))
                    .build();

            long t0 = System.nanoTime();
            HttpResponse<InputStream> res = client.send(
                    buildGetRequest(zipUrl, cookie, null, null),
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
                    } else if (totalBytes == 0 && read == 1) {
                        b0 = buf[0] & 0xFF;
                    } else if (totalBytes == 1 && b1 < 0 && read >= 1) {
                        b1 = buf[0] & 0xFF;
                    }
                    totalBytes += read;
                }
            }
            double elapsedMs = (System.nanoTime() - t0) / 1_000_000.0;

            List<String> transferEncodings = res.headers().allValues("Transfer-Encoding");
            boolean isChunked = transferEncodings.stream()
                    .anyMatch(v -> v.toLowerCase(Locale.ROOT).contains("chunked"));
            boolean isZipSignature = (b0 == 'P' && b1 == 'K');

            System.out.printf("    HTTP %d | Transfer-Encoding=%s | streamed=%d bytes in %.2f ms | PK-magic=%s%n",
                    res.statusCode(), transferEncodings, totalBytes, elapsedMs, isZipSignature);

            boolean pass = res.statusCode() == 200 && isChunked && isZipSignature;
            summary.add(new SummaryRow(
                    "5c",
                    "ZIP Streaming Chunked Transfer",
                    pass ? "PASS" : "FAIL",
                    String.format(Locale.US, "HTTP %d, TE=%s, %dB (%.1f ms)",
                            res.statusCode(), transferEncodings, totalBytes, elapsedMs)
            ));
        } catch (Exception ex) {
            System.out.println("    FAIL: " + ex.getMessage());
            summary.add(new SummaryRow(
                    "5c",
                    "ZIP Streaming Chunked Transfer",
                    "FAIL",
                    "Error: " + ex.getMessage()
            ));
        }
    }

    private static HttpRequest buildGetRequest(
            String url,
            String cookie,
            String extraHeaderName,
            String extraHeaderValue
    ) {
        HttpRequest.Builder builder = HttpRequest.newBuilder()
                .uri(URI.create(url))
                .timeout(Duration.ofSeconds(10))
                .GET();
        if (cookie != null && !cookie.isBlank()) {
            builder.header("Cookie", cookie);
        }
        if (extraHeaderName != null && extraHeaderValue != null) {
            builder.header(extraHeaderName, extraHeaderValue);
        }
        return builder.build();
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
        String border = "+----+-----------------------------------------+--------+----------------------------------------------------+";
        System.out.println();
        System.out.println(border);
        System.out.printf("| %-2s | %-39s | %-6s | %-50s |%n",
                "#", "Protocol / Network Check", "Status", "Measured Result / Details");
        System.out.println(border);
        for (SummaryRow row : rows) {
            System.out.printf("| %-2s | %-39s | %-6s | %-50s |%n",
                    truncate(row.id(), 2),
                    truncate(row.checkName(), 39),
                    truncate(row.status(), 6),
                    truncate(row.details(), 50));
        }
        System.out.println(border);
    }
}
