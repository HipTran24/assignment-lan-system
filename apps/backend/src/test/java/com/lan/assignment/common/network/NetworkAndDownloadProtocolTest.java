package com.lan.assignment.common.network;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;

import java.net.DatagramPacket;
import java.net.DatagramSocket;
import java.net.InetAddress;
import java.net.SocketTimeoutException;
import java.net.URLDecoder;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.MessageDigest;
import java.time.Instant;
import java.util.Arrays;
import java.util.HexFormat;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class NetworkAndDownloadProtocolTest {

    private final HttpDownloadHelper downloadHelper = new HttpDownloadHelper();

    @TempDir
    Path tempDir;

    @Test
    void udpDiscoveryResponder_ephemeralPort_respondsToMagicAndIgnoresUnknownPackets() throws Exception {
        UdpDiscoveryResponder responder = new UdpDiscoveryResponder(
                true,
                0,
                "DISCOVER_ASSIGNMENT_LAN",
                "192.168.1.88",
                8080
        );

        responder.start();
        try {
            assertTrue(responder.isRunning(), "Responder should be running after start()");
            int boundPort = responder.getBoundPort();
            assertTrue(boundPort > 0, "Ephemeral bound UDP port must be > 0");

            InetAddress loopback = InetAddress.getByName("127.0.0.1");
            try (DatagramSocket clientSocket = new DatagramSocket()) {
                // 1. Unknown magic string must be ignored
                clientSocket.setSoTimeout(200);
                byte[] unknown = "UNKNOWN_DISCOVERY_PACKET".getBytes(StandardCharsets.UTF_8);
                clientSocket.send(new DatagramPacket(unknown, unknown.length, loopback, boundPort));
                byte[] ignoredBuf = new byte[512];
                assertThrows(SocketTimeoutException.class,
                        () -> clientSocket.receive(new DatagramPacket(ignoredBuf, ignoredBuf.length)));

                // 2. Oversized packet (> 256 bytes) must be ignored safely without crashing the loop
                byte[] oversized = new byte[600];
                Arrays.fill(oversized, (byte) 'A');
                clientSocket.send(new DatagramPacket(oversized, oversized.length, loopback, boundPort));
                assertThrows(SocketTimeoutException.class,
                        () -> clientSocket.receive(new DatagramPacket(ignoredBuf, ignoredBuf.length)));

                // 3. Valid magic string (with surrounding whitespace) must receive JSON response within 1s
                clientSocket.setSoTimeout(1000);
                byte[] magic = "  DISCOVER_ASSIGNMENT_LAN \r\n".getBytes(StandardCharsets.UTF_8);
                clientSocket.send(new DatagramPacket(magic, magic.length, loopback, boundPort));

                byte[] replyBuf = new byte[512];
                DatagramPacket replyPacket = new DatagramPacket(replyBuf, replyBuf.length);
                clientSocket.receive(replyPacket);

                String json = new String(
                        replyPacket.getData(),
                        replyPacket.getOffset(),
                        replyPacket.getLength(),
                        StandardCharsets.UTF_8
                );
                assertTrue(json.contains("\"app\":\"assignment-lan\""), () -> "Unexpected JSON: " + json);
                assertTrue(json.contains("\"version\":\"1.0\""), () -> "Unexpected JSON: " + json);
                assertTrue(json.contains("\"host\":\"192.168.1.88\""), () -> "Unexpected JSON: " + json);
                assertTrue(json.contains("\"port\":8080"), () -> "Unexpected JSON: " + json);

                Matcher serverTimeMatcher = Pattern.compile("\"serverTime\":\"([^\"]+)\"").matcher(json);
                assertTrue(serverTimeMatcher.find(), () -> "Missing serverTime in JSON: " + json);
                assertDoesNotThrow(() -> Instant.parse(serverTimeMatcher.group(1)));
            }
        } finally {
            responder.stop();
        }

        assertFalse(responder.isRunning(), "Responder should stop cleanly");
        assertEquals(-1, responder.getBoundPort());
    }

    @Test
    void httpDownloadHelper_full200Ok_setsRfc5987VietnameseFilenameEtagAndVerifiesSha256() throws Exception {
        // 150 KiB payload exercises multiple 64 KiB streaming chunks
        byte[] content = new byte[150 * 1024];
        for (int i = 0; i < content.length; i++) {
            content[i] = (byte) ((i * 31 + 7) & 0xFF);
        }
        Path file = tempDir.resolve("vietnamese-submission.pdf");
        Files.write(file, content);
        String sha256 = sha256Hex(content);
        String originalName = "Bài tập Lập trình Mạng - Đặng Văn Ánh.pdf";

        MockHttpServletRequest request = new MockHttpServletRequest("GET", "/api/v1/files/1");
        MockHttpServletResponse response = new MockHttpServletResponse();

        HttpDownloadHelper.DownloadOutcome outcome = downloadHelper.streamFile(
                file,
                originalName,
                sha256,
                content.length,
                "application/pdf",
                request,
                response
        );

        assertEquals(200, response.getStatus());
        assertEquals(200, outcome.statusCode());
        assertEquals(content.length, outcome.bytesWritten());
        assertTrue(outcome.integrityVerified());
        assertFalse(outcome.integrityMismatch());

        assertEquals("\"" + sha256 + "\"", response.getHeader("ETag"));
        assertEquals("bytes", response.getHeader("Accept-Ranges"));
        assertEquals("private, must-revalidate", response.getHeader("Cache-Control"));
        assertEquals("nosniff", response.getHeader("X-Content-Type-Options"));
        assertEquals("application/pdf", response.getContentType());
        assertEquals(String.valueOf(content.length), response.getHeader("Content-Length"));

        String disposition = response.getHeader("Content-Disposition");
        assertNotNull(disposition);
        assertTrue(disposition.startsWith(
                "attachment; filename=\"Bai tap Lap trinh Mang - Dang Van Anh.pdf\"; filename*=UTF-8''"),
                () -> "Unexpected Content-Disposition: " + disposition);

        String encodedPart = disposition.substring(disposition.indexOf("UTF-8''") + "UTF-8''".length());
        assertFalse(encodedPart.contains("+"), "RFC 5987 spaces must use %20, not '+'");
        String decodedUtf8 = URLDecoder.decode(encodedPart, StandardCharsets.UTF_8);
        assertEquals(originalName, decodedUtf8);

        assertArrayEquals(content, response.getContentAsByteArray());
    }

    @Test
    void httpDownloadHelper_ifNoneMatch_returns304WithZeroBytes() throws Exception {
        byte[] content = "Cached assignment content".getBytes(StandardCharsets.UTF_8);
        Path file = tempDir.resolve("cached.txt");
        Files.write(file, content);
        String sha256 = sha256Hex(content);

        // Exact strong ETag match
        MockHttpServletRequest req1 = new MockHttpServletRequest("GET", "/api/v1/files/2");
        req1.addHeader("If-None-Match", "\"" + sha256 + "\"");
        MockHttpServletResponse res1 = new MockHttpServletResponse();

        HttpDownloadHelper.DownloadOutcome out1 = downloadHelper.streamFile(
                file, "cached.txt", sha256, content.length, "text/plain", req1, res1
        );
        assertEquals(304, res1.getStatus());
        assertEquals(304, out1.statusCode());
        assertEquals(0, res1.getContentAsByteArray().length);
        assertEquals("\"" + sha256 + "\"", res1.getHeader("ETag"));
        assertEquals("bytes", res1.getHeader("Accept-Ranges"));
        assertEquals("nosniff", res1.getHeader("X-Content-Type-Options"));

        // Wildcard If-None-Match: *
        MockHttpServletRequest req2 = new MockHttpServletRequest("GET", "/api/v1/files/2");
        req2.addHeader("If-None-Match", "*");
        MockHttpServletResponse res2 = new MockHttpServletResponse();

        downloadHelper.streamFile(file, "cached.txt", sha256, content.length, "text/plain", req2, res2);
        assertEquals(304, res2.getStatus());
        assertEquals(0, res2.getContentAsByteArray().length);
    }

    @Test
    void httpDownloadHelper_validByteRanges_return206PartialContentAndExactSlices() throws Exception {
        byte[] content = "0123456789ABCDEFGHIJKLMNOPQRSTUVWXYZ".getBytes(StandardCharsets.US_ASCII);
        Path file = tempDir.resolve("alphabet.txt");
        Files.write(file, content);
        String sha256 = sha256Hex(content);

        // 1. Explicit range bytes=0-9
        MockHttpServletRequest reqSlice = new MockHttpServletRequest("GET", "/api/v1/files/3");
        reqSlice.addHeader("Range", "bytes=0-9");
        MockHttpServletResponse resSlice = new MockHttpServletResponse();

        HttpDownloadHelper.DownloadOutcome outcome = downloadHelper.streamFile(
                file, "alphabet.txt", sha256, content.length, "text/plain", reqSlice, resSlice
        );
        assertEquals(206, resSlice.getStatus());
        assertEquals(206, outcome.statusCode());
        assertEquals(10L, outcome.bytesWritten());
        assertEquals("bytes 0-9/36", resSlice.getHeader("Content-Range"));
        assertEquals("10", resSlice.getHeader("Content-Length"));
        assertEquals("0123456789", resSlice.getContentAsString());

        // 2. Suffix range bytes=-6
        MockHttpServletRequest reqSuffix = new MockHttpServletRequest("GET", "/api/v1/files/3");
        reqSuffix.addHeader("Range", "bytes=-6");
        MockHttpServletResponse resSuffix = new MockHttpServletResponse();

        downloadHelper.streamFile(file, "alphabet.txt", sha256, content.length, "text/plain", reqSuffix, resSuffix);
        assertEquals(206, resSuffix.getStatus());
        assertEquals("bytes 30-35/36", resSuffix.getHeader("Content-Range"));
        assertEquals("UVWXYZ", resSuffix.getContentAsString());

        // 3. Open-ended range bytes=26-
        MockHttpServletRequest reqOpen = new MockHttpServletRequest("GET", "/api/v1/files/3");
        reqOpen.addHeader("Range", "bytes=26-");
        MockHttpServletResponse resOpen = new MockHttpServletResponse();

        downloadHelper.streamFile(file, "alphabet.txt", sha256, content.length, "text/plain", reqOpen, resOpen);
        assertEquals(206, resOpen.getStatus());
        assertEquals("bytes 26-35/36", resOpen.getHeader("Content-Range"));
        assertEquals("QRSTUVWXYZ", resOpen.getContentAsString());
    }

    @Test
    void httpDownloadHelper_invalidRanges_return416RangeNotSatisfiable() throws Exception {
        byte[] content = "0123456789ABCDEFGHIJKLMNOPQRSTUVWXYZ".getBytes(StandardCharsets.US_ASCII);
        Path file = tempDir.resolve("range416.txt");
        Files.write(file, content);
        String sha256 = sha256Hex(content);

        for (String invalidRange : List.of("bytes=36-50", "bytes=20-10", "items=0-5", "bytes=-0", "bytes=abc-def")) {
            MockHttpServletRequest req = new MockHttpServletRequest("GET", "/api/v1/files/4");
            req.addHeader("Range", invalidRange);
            MockHttpServletResponse res = new MockHttpServletResponse();

            HttpDownloadHelper.DownloadOutcome outcome = downloadHelper.streamFile(
                    file, "range416.txt", sha256, content.length, "text/plain", req, res
            );
            assertEquals(416, res.getStatus(), "Expected 416 for Range: " + invalidRange);
            assertEquals(416, outcome.statusCode());
            assertEquals("bytes */36", res.getHeader("Content-Range"));
            assertEquals(0, res.getContentAsByteArray().length);
        }
    }

    @Test
    void httpDownloadHelper_corruptedSha256_detectsIntegrityMismatchOnFullStream() throws Exception {
        byte[] content = "Tampered disk payload".getBytes(StandardCharsets.UTF_8);
        Path file = tempDir.resolve("tampered.bin");
        Files.write(file, content);
        String wrongSha256 = "0".repeat(64);

        MockHttpServletRequest req = new MockHttpServletRequest("GET", "/api/v1/files/5");
        MockHttpServletResponse res = new MockHttpServletResponse();

        HttpDownloadHelper.DownloadOutcome outcome = downloadHelper.streamFile(
                file, "tampered.bin", wrongSha256, content.length, "application/octet-stream", req, res
        );

        assertEquals(200, res.getStatus());
        assertFalse(outcome.integrityVerified());
        assertTrue(outcome.integrityMismatch(), "Mismatch against expectedSha256 must be flagged (FC-04.02)");
    }

    @Test
    void lanNetworkUtils_enumeratesPrimaryIpAndBroadcastTargetsSafely() throws Exception {
        String primaryIp = LanNetworkUtils.resolvePrimaryLanIpv4();
        assertNotNull(primaryIp);
        assertFalse(primaryIp.isBlank());

        List<InetAddress> broadcasts = LanNetworkUtils.listBroadcastAddresses();
        assertTrue(broadcasts.contains(InetAddress.getByName("255.255.255.255")));
    }

    private static String sha256Hex(byte[] bytes) throws Exception {
        MessageDigest digest = MessageDigest.getInstance("SHA-256");
        return HexFormat.of().formatHex(digest.digest(bytes));
    }
}
