package com.lan.assignment.common.network;

import com.lan.assignment.common.config.AppProperties;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.SmartLifecycle;
import org.springframework.stereotype.Component;

import java.net.DatagramPacket;
import java.net.DatagramSocket;
import java.net.InetSocketAddress;
import java.net.SocketException;
import java.nio.charset.StandardCharsets;
import java.time.Instant;

/**
 * Listens for UDP Broadcast discovery probes (default 0.0.0.0:8081) so LAN clients
 * and diagnostic tools can automatically locate the HTTP server IP, port, and UTC clock.
 */
@Component
public class UdpDiscoveryResponder implements SmartLifecycle {

    public static final String DEFAULT_MAGIC_REQUEST = "DISCOVER_ASSIGNMENT_LAN";

    private static final Logger log = LoggerFactory.getLogger(UdpDiscoveryResponder.class);
    private static final int RECEIVE_BUFFER_SIZE = 1024;
    private static final int MAX_VALID_PACKET_BYTES = 256;

    private final boolean enabled;
    private final int configuredUdpPort;
    private final String expectedMagic;
    private final String configuredAdvertisedHost;
    private final int httpPort;

    private volatile boolean running = false;
    private volatile DatagramSocket socket;
    private volatile Thread listenerThread;

    @Autowired
    public UdpDiscoveryResponder(
            AppProperties props,
            @Value("${server.port:8080}") int httpPort
    ) {
        this(props.discovery(), httpPort);
    }

    public UdpDiscoveryResponder(AppProperties.Discovery discovery, int httpPort) {
        this(
                discovery != null && discovery.enabled(),
                discovery != null ? discovery.udpPort() : 8081,
                discovery != null ? discovery.magicRequest() : DEFAULT_MAGIC_REQUEST,
                discovery != null ? discovery.advertisedHost() : null,
                httpPort
        );
    }

    public UdpDiscoveryResponder(
            boolean enabled,
            int udpPort,
            String magicRequest,
            String advertisedHost,
            int httpPort
    ) {
        this.enabled = enabled;
        this.configuredUdpPort = udpPort;
        this.expectedMagic = (magicRequest == null || magicRequest.isBlank())
                ? DEFAULT_MAGIC_REQUEST
                : magicRequest.trim();
        this.configuredAdvertisedHost = (advertisedHost == null || advertisedHost.isBlank())
                ? null
                : advertisedHost.trim();
        this.httpPort = httpPort;
    }

    @Override
    public synchronized void start() {
        if (!enabled || running) {
            return;
        }
        try {
            DatagramSocket boundSocket = new DatagramSocket(null);
            boundSocket.setBroadcast(true);
            boundSocket.bind(new InetSocketAddress("0.0.0.0", configuredUdpPort));
            int actualPort = boundSocket.getLocalPort();

            this.socket = boundSocket;
            this.running = true;
            this.listenerThread = Thread.ofPlatform()
                    .name("udp-discovery-" + actualPort)
                    .daemon(true)
                    .start(this::listenLoop);

            log.info("UDP Discovery Responder listening on 0.0.0.0:{} (advertising HTTP port {})",
                    actualPort, httpPort);
        } catch (SocketException ex) {
            log.warn("Could not bind UDP discovery port 0.0.0.0:{}: {}",
                    configuredUdpPort, ex.getMessage());
        }
    }

    /**
     * Returns the actual bound UDP port (useful when configured with ephemeral port {@code 0} in tests),
     * or {@code -1} when not running.
     */
    public int getBoundPort() {
        DatagramSocket active = this.socket;
        if (!running || active == null || active.isClosed()) {
            return -1;
        }
        return active.getLocalPort();
    }

    private void listenLoop() {
        byte[] buffer = new byte[RECEIVE_BUFFER_SIZE];
        DatagramSocket activeSocket = this.socket;

        while (running && activeSocket != null && !activeSocket.isClosed()) {
            try {
                DatagramPacket packet = new DatagramPacket(buffer, buffer.length);
                activeSocket.receive(packet);

                int length = packet.getLength();
                if (length <= 0 || length > MAX_VALID_PACKET_BYTES
                        || packet.getAddress() == null || packet.getPort() <= 0) {
                    continue;
                }

                String payload = new String(
                        packet.getData(),
                        packet.getOffset(),
                        length,
                        StandardCharsets.UTF_8
                ).trim();

                if (!expectedMagic.equals(payload)) {
                    continue;
                }

                String host = resolveAdvertisedHost();
                String serverTime = Instant.now().toString();
                String reply = "{\"app\":\"assignment-lan\",\"version\":\"1.0\",\"host\":\""
                        + escapeJson(host) + "\",\"port\":" + httpPort
                        + ",\"serverTime\":\"" + serverTime + "\"}";

                byte[] replyBytes = reply.getBytes(StandardCharsets.UTF_8);
                DatagramPacket response = new DatagramPacket(
                        replyBytes,
                        replyBytes.length,
                        packet.getAddress(),
                        packet.getPort()
                );
                activeSocket.send(response);
            } catch (SocketException sockEx) {
                if (!running || activeSocket.isClosed()) {
                    break;
                }
                log.debug("UDP discovery socket error: {}", sockEx.getMessage());
            } catch (Exception ex) {
                if (running) {
                    log.debug("UDP discovery packet handling error: {}", ex.getMessage());
                }
            }
        }
    }

    private String resolveAdvertisedHost() {
        if (configuredAdvertisedHost != null) {
            return configuredAdvertisedHost;
        }
        return LanNetworkUtils.resolvePrimaryLanIpv4();
    }

    private static String escapeJson(String value) {
        if (value == null) {
            return "";
        }
        return value.replace("\\", "\\\\").replace("\"", "\\\"");
    }

    @Override
    public synchronized void stop() {
        running = false;
        DatagramSocket activeSocket = this.socket;
        this.socket = null;
        if (activeSocket != null && !activeSocket.isClosed()) {
            activeSocket.close();
        }
        Thread thread = this.listenerThread;
        this.listenerThread = null;
        if (thread != null && thread != Thread.currentThread()) {
            try {
                thread.join(1000);
            } catch (InterruptedException ex) {
                Thread.currentThread().interrupt();
            }
        }
    }

    @Override
    public boolean isRunning() {
        return running;
    }
}
