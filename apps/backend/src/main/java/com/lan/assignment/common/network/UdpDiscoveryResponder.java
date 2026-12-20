package com.lan.assignment.common.network;

import com.lan.assignment.common.config.AppProperties;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.SmartLifecycle;
import org.springframework.stereotype.Component;

import java.net.DatagramPacket;
import java.net.DatagramSocket;
import java.net.Inet4Address;
import java.net.InetAddress;
import java.net.NetworkInterface;
import java.net.SocketException;
import java.nio.charset.StandardCharsets;
import java.util.Enumeration;

/**
 * Lang nghe UDP Broadcast (mac dinh cong 8081) de client trong LAN
 * tu dong do tim IP may chu ma khong can go IP thu cong.
 */
@Component
public class UdpDiscoveryResponder implements SmartLifecycle {

    private static final Logger log = LoggerFactory.getLogger(UdpDiscoveryResponder.class);
    private static final int BUFFER_SIZE = 512;

    private final AppProperties.Discovery discovery;
    private final int httpPort;

    private volatile boolean running = false;
    private DatagramSocket socket;
    private Thread listenerThread;

    public UdpDiscoveryResponder(
            AppProperties props,
            @Value("${server.port:8080}") int httpPort
    ) {
        this.discovery = props.discovery();
        this.httpPort = httpPort;
    }

    @Override
    public void start() {
        if (!discovery.enabled() || running) {
            return;
        }
        try {
            socket = new DatagramSocket(discovery.udpPort());
            socket.setBroadcast(true);
            running = true;

            listenerThread = Thread.ofPlatform()
                    .name("udp-discovery-" + discovery.udpPort())
                    .daemon(true)
                    .start(this::listenLoop);

            log.info("UDP Discovery Responder listening on 0.0.0.0:{}", discovery.udpPort());
        } catch (SocketException ex) {
            log.warn("Could not bind UDP discovery port {}: {}", discovery.udpPort(), ex.getMessage());
        }
    }

    private void listenLoop() {
        byte[] buffer = new byte[BUFFER_SIZE];
        String expected = discovery.magicRequest() == null || discovery.magicRequest().isBlank()
                ? "DISCOVER_ASSIGNMENT_LAN"
                : discovery.magicRequest().trim();

        while (running && socket != null && !socket.isClosed()) {
            try {
                DatagramPacket packet = new DatagramPacket(buffer, buffer.length);
                socket.receive(packet);
                String payload = new String(
                        packet.getData(),
                        packet.getOffset(),
                        packet.getLength(),
                        StandardCharsets.UTF_8
                ).trim();

                if (!expected.equals(payload)) {
                    continue;
                }

                String host = resolveAdvertisedHost();
                String reply = "{\"app\":\"assignment-lan\",\"version\":\"1.0\",\"host\":\""
                        + host + "\",\"port\":" + httpPort + "}";
                byte[] replyBytes = reply.getBytes(StandardCharsets.UTF_8);
                DatagramPacket response = new DatagramPacket(
                        replyBytes,
                        replyBytes.length,
                        packet.getAddress(),
                        packet.getPort()
                );
                socket.send(response);
            } catch (Exception ex) {
                if (running) {
                    log.debug("UDP discovery receive/send error: {}", ex.getMessage());
                }
            }
        }
    }

    private String resolveAdvertisedHost() {
        if (discovery.advertisedHost() != null && !discovery.advertisedHost().isBlank()) {
            return discovery.advertisedHost().trim();
        }
        try {
            Enumeration<NetworkInterface> interfaces = NetworkInterface.getNetworkInterfaces();
            while (interfaces.hasMoreElements()) {
                NetworkInterface ni = interfaces.nextElement();
                if (!ni.isUp() || ni.isLoopback() || ni.isVirtual()) {
                    continue;
                }
                Enumeration<InetAddress> addrs = ni.getInetAddresses();
                while (addrs.hasMoreElements()) {
                    InetAddress addr = addrs.nextElement();
                    if (addr instanceof Inet4Address && !addr.isLoopbackAddress() && addr.isSiteLocalAddress()) {
                        return addr.getHostAddress();
                    }
                }
            }
        } catch (SocketException ignored) {
            // Fallback below
        }
        return "127.0.0.1";
    }

    @Override
    public void stop() {
        running = false;
        if (socket != null && !socket.isClosed()) {
            socket.close();
        }
    }

    @Override
    public boolean isRunning() {
        return running;
    }
}
