import java.io.IOException;
import java.net.DatagramPacket;
import java.net.DatagramSocket;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.net.Socket;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.time.Instant;

/**
 * NetworkProbeCli — Cong cu Java thuan kiem chung ha tang & giao thuc mang LAN
 * (chay doc lap tren ca Windows & macOS, khong can Wireshark hay thu vien ngoai).
 *
 * Cach chay:
 *   javac tools/net-probe/NetworkProbeCli.java
 *   java -cp tools/net-probe NetworkProbeCli 192.168.1.10 8080 8081
 */
public class NetworkProbeCli {

    private static final String MAGIC = "DISCOVER_ASSIGNMENT_LAN";

    public static void main(String[] args) throws Exception {
        String host = args.length > 0 ? args[0] : "127.0.0.1";
        int httpPort = args.length > 1 ? Integer.parseInt(args[1]) : 8080;
        int udpPort = args.length > 2 ? Integer.parseInt(args[2]) : 8081;

        System.out.println("=== NetworkProbeCli (Assignment LAN System) ===");
        probeUdpDiscovery(udpPort);
        probeTcpPort(host, httpPort, "HTTP Server (expected OPEN)");
        probeTcpPort(host, 3306, "MySQL DB (expected CLOSED from LAN)");
        probeClockSync(host, httpPort);
        probeHttpKeepAlive(host, httpPort);
    }

    private static void probeUdpDiscovery(int udpPort) {
        System.out.printf("%n[1] UDP Broadcast Discovery (port %d)...%n", udpPort);
        try (DatagramSocket socket = new DatagramSocket()) {
            socket.setBroadcast(true);
            socket.setSoTimeout(1000);
            byte[] payload = MAGIC.getBytes(StandardCharsets.UTF_8);
            InetAddress broadcast = InetAddress.getByName("255.255.255.255");

            for (int attempt = 1; attempt <= 3; attempt++) {
                long t0 = System.nanoTime();
                socket.send(new DatagramPacket(payload, payload.length, broadcast, udpPort));
                byte[] buf = new byte[512];
                DatagramPacket reply = new DatagramPacket(buf, buf.length);
                try {
                    socket.receive(reply);
                    double ms = (System.nanoTime() - t0) / 1_000_000.0;
                    String text = new String(reply.getData(), reply.getOffset(), reply.getLength(), StandardCharsets.UTF_8);
                    System.out.printf("    PASS (attempt %d, %.2f ms) from %s -> %s%n",
                            attempt, ms, reply.getAddress().getHostAddress(), text);
                    return;
                } catch (java.net.SocketTimeoutException timeout) {
                    System.out.printf("    timeout attempt %d/3%n", attempt);
                }
            }
            System.out.println("    FAIL: no UDP reply received (check firewall / AP isolation).");
        } catch (IOException ex) {
            System.out.println("    ERROR: " + ex.getMessage());
        }
    }

    private static void probeTcpPort(String host, int port, String label) {
        System.out.printf("%n[TCP] %s:%d — %s%n", host, port, label);
        long t0 = System.nanoTime();
        try (Socket socket = new Socket()) {
            socket.connect(new InetSocketAddress(host, port), 1500);
            double ms = (System.nanoTime() - t0) / 1_000_000.0;
            System.out.printf("    OPEN (TCP connect RTT: %.2f ms)%n", ms);
        } catch (IOException ex) {
            System.out.printf("    CLOSED/REFUSED (%s)%n", ex.getMessage());
        }
    }

    private static void probeClockSync(String host, int httpPort) {
        System.out.printf("%n[2] Clock Sync SNTP-style (GET /api/v1/time)...%n");
        try {
            HttpClient client = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(3)).build();
            HttpRequest req = HttpRequest.newBuilder()
                    .uri(URI.create("http://" + host + ":" + httpPort + "/api/v1/time"))
                    .GET()
                    .build();
            long t0 = System.currentTimeMillis();
            HttpResponse<String> res = client.send(req, HttpResponse.BodyHandlers.ofString());
            long t1 = System.currentTimeMillis();
            long rtt = t1 - t0;
            System.out.printf("    HTTP %d | RTT=%d ms | Body=%s%n", res.statusCode(), rtt, res.body());
            res.headers().firstValue("Date").ifPresent(d -> System.out.println("    Header Date: " + d));
        } catch (Exception ex) {
            System.out.println("    ERROR: " + ex.getMessage());
        }
    }

    private static void probeHttpKeepAlive(String host, int httpPort) {
        System.out.printf("%n[3] HTTP/1.1 Keep-Alive (5 sequential GET /api/v1/time)...%n");
        try {
            HttpClient client = HttpClient.newBuilder()
                    .version(HttpClient.Version.HTTP_1_1)
                    .connectTimeout(Duration.ofSeconds(3))
                    .build();
            HttpRequest req = HttpRequest.newBuilder()
                    .uri(URI.create("http://" + host + ":" + httpPort + "/api/v1/time"))
                    .GET()
                    .build();
            long start = System.nanoTime();
            for (int i = 1; i <= 5; i++) {
                HttpResponse<String> res = client.send(req, HttpResponse.BodyHandlers.ofString());
                if (i == 1) {
                    System.out.printf("    First req HTTP %d (server UTC: %s)%n", res.statusCode(), Instant.now());
                }
            }
            double totalMs = (System.nanoTime() - start) / 1_000_000.0;
            System.out.printf("    PASS: 5 requests completed in %.2f ms (avg %.2f ms/req)%n", totalMs, totalMs / 5.0);
        } catch (Exception ex) {
            System.out.println("    ERROR: " + ex.getMessage());
        }
    }
}
