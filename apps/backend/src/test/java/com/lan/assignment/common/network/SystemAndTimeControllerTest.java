package com.lan.assignment.common.network;

import com.lan.assignment.common.config.AppProperties;
import com.lan.assignment.common.storage.StorageService;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;

import java.lang.reflect.Method;
import java.nio.file.Path;
import java.time.Instant;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

class SystemAndTimeControllerTest {

    @TempDir
    Path tempDir;

    @Test
    void timeController_returnsUtcIso8601EpochMsAndNoStoreCacheHeader() {
        TimeController controller = new TimeController();
        long before = System.currentTimeMillis();

        ResponseEntity<ServerTimeDto> response = controller.serverTime();

        long after = System.currentTimeMillis();
        assertEquals(HttpStatus.OK, response.getStatusCode());
        assertNotNull(response.getBody());
        assertTrue(
                response.getHeaders().getFirst(HttpHeaders.CACHE_CONTROL) != null
                        && response.getHeaders().getFirst(HttpHeaders.CACHE_CONTROL).contains("no-store"),
                "GET /api/v1/time phai tat cache (no-store)"
        );

        ServerTimeDto dto = response.getBody();
        Instant parsed = assertDoesNotThrow(() -> Instant.parse(dto.serverTime()));
        assertEquals(parsed.toEpochMilli(), dto.epochMs());
        assertTrue(dto.epochMs() >= before && dto.epochMs() <= after);
    }

    @Test
    void systemStatusService_returnsExpectedLanMetricsAndDiskSpace() throws Exception {
        AppProperties props = buildProps(tempDir, "192.168.1.10", 8081);
        StorageService storageService = new StorageService(props);
        UdpDiscoveryResponder responder = new UdpDiscoveryResponder(false, 8081, "DISCOVER_ASSIGNMENT_LAN", "192.168.1.10", 8080);

        SystemStatusService service = new SystemStatusService(
                props,
                storageService,
                responder,
                8080,
                "jdbc:mysql://127.0.0.1:3306/assignment_lan?useUnicode=true",
                (host, port) -> false
        );

        SystemStatusController controller = new SystemStatusController(service);
        ResponseEntity<SystemStatusDto> response = controller.systemStatus();

        assertEquals(HttpStatus.OK, response.getStatusCode());
        SystemStatusDto dto = response.getBody();
        assertNotNull(dto);
        assertEquals("192.168.1.10", dto.lanIp());
        assertEquals(8080, dto.httpPort());
        assertEquals(8081, dto.discoveryUdpPort());
        assertFalse(dto.dbPortExposedToLan());
        assertTrue(dto.usableDiskBytes() > 0, "usableDiskBytes must be > 0");
        assertTrue(dto.uptimeSeconds() >= 0, "uptimeSeconds must be >= 0");
        assertDoesNotThrow(() -> Instant.parse(dto.serverTime()));
    }

    @Test
    void systemStatusService_detectsDbExposureWhenNonLoopbackOrLanPortOpen() throws Exception {
        AppProperties props = buildProps(tempDir, "192.168.1.10", 8081);
        StorageService storageService = new StorageService(props);
        UdpDiscoveryResponder responder = new UdpDiscoveryResponder(false, 8081, "DISCOVER_ASSIGNMENT_LAN", "192.168.1.10", 8080);

        SystemStatusService remoteDbService = new SystemStatusService(
                props,
                storageService,
                responder,
                8080,
                "jdbc:mysql://192.168.1.20:3306/assignment_lan",
                (host, port) -> false
        );
        assertTrue(remoteDbService.getSystemStatus().dbPortExposedToLan());

        SystemStatusService exposedLanDbService = new SystemStatusService(
                props,
                storageService,
                responder,
                8080,
                "jdbc:mysql://127.0.0.1:3306/assignment_lan",
                (host, port) -> host.equals("192.168.1.10") && port == 3306
        );
        assertTrue(exposedLanDbService.getSystemStatus().dbPortExposedToLan());
    }

    @Test
    void systemStatusController_requiresAdminRoleAnnotation() throws NoSuchMethodException {
        Method method = SystemStatusController.class.getMethod("systemStatus");
        PreAuthorize annotation = method.getAnnotation(PreAuthorize.class);
        assertNotNull(annotation, "GET /api/v1/admin/system must declare @PreAuthorize");
        assertEquals("hasRole('ADMIN')", annotation.value());
    }

    private static AppProperties buildProps(Path baseDir, String advertisedHost, int udpPort) {
        return new AppProperties(
                new AppProperties.Discovery(false, udpPort, advertisedHost, "DISCOVER_ASSIGNMENT_LAN"),
                new AppProperties.Storage(
                        baseDir.toString(),
                        1024L,
                        5,
                        52_428_800L,
                        List.of("pdf", "zip", "java", "md")
                )
        );
    }
}
