package com.lan.assignment.common.network;

import java.net.Inet4Address;
import java.net.InetAddress;
import java.net.InterfaceAddress;
import java.net.NetworkInterface;
import java.net.SocketException;
import java.net.UnknownHostException;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.Enumeration;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;

/**
 * Cross-platform LAN network interface discovery utilities for Windows and macOS.
 * Enumerates active non-loopback IPv4 addresses and directed subnet broadcast addresses
 * while prioritizing physical Wi-Fi/Ethernet adapters over virtual/tunnel interfaces.
 */
public final class LanNetworkUtils {

    private static final List<String> VIRTUAL_INTERFACE_HINTS = List.of(
            "utun", "awdl", "llw", "bridge", "docker", "br-", "veth",
            "vmnet", "vbox", "virbr", "wsl", "vethernet", "hyper-v",
            "tap", "tun", "tailscale", "zerotier"
    );

    private LanNetworkUtils() {
    }

    public record LanInterfaceInfo(
            String interfaceName,
            String displayName,
            Inet4Address ipv4Address,
            InetAddress broadcastAddress,
            short networkPrefixLength,
            boolean likelyVirtual
    ) {
    }

    /**
     * Lists all active, non-loopback, non-link-local IPv4 LAN interface bindings,
     * sorted with physical site-local LAN interfaces first.
     */
    public static List<LanInterfaceInfo> listActiveIpv4LanInterfaces() {
        List<LanInterfaceInfo> results = new ArrayList<>();
        try {
            Enumeration<NetworkInterface> interfaces = NetworkInterface.getNetworkInterfaces();
            if (interfaces == null) {
                return List.of();
            }
            while (interfaces.hasMoreElements()) {
                NetworkInterface ni = interfaces.nextElement();
                if (!isUsableInterface(ni)) {
                    continue;
                }
                boolean likelyVirtual = isLikelyVirtualInterface(ni);
                for (InterfaceAddress ia : ni.getInterfaceAddresses()) {
                    InetAddress addr = ia.getAddress();
                    if (addr instanceof Inet4Address ipv4
                            && !ipv4.isLoopbackAddress()
                            && !ipv4.isLinkLocalAddress()
                            && !ipv4.isMulticastAddress()) {
                        results.add(new LanInterfaceInfo(
                                ni.getName(),
                                ni.getDisplayName() != null ? ni.getDisplayName() : ni.getName(),
                                ipv4,
                                ia.getBroadcast(),
                                ia.getNetworkPrefixLength(),
                                likelyVirtual
                        ));
                    }
                }
            }
        } catch (SocketException ignored) {
            return List.of();
        }

        results.sort(Comparator
                .comparing(LanInterfaceInfo::likelyVirtual)
                .thenComparing(info -> !info.ipv4Address().isSiteLocalAddress())
                .thenComparing(LanInterfaceInfo::interfaceName));
        return List.copyOf(results);
    }

    /**
     * Returns distinct active non-loopback IPv4 host strings in priority order.
     */
    public static List<String> listActiveLanIpv4Addresses() {
        Set<String> ips = new LinkedHashSet<>();
        for (LanInterfaceInfo info : listActiveIpv4LanInterfaces()) {
            ips.add(info.ipv4Address().getHostAddress());
        }
        return List.copyOf(ips);
    }

    /**
     * Resolves the best primary LAN IPv4 address for advertising to LAN peers,
     * falling back to {@code 127.0.0.1} when no active LAN interface is present.
     */
    public static String resolvePrimaryLanIpv4() {
        List<LanInterfaceInfo> interfaces = listActiveIpv4LanInterfaces();
        if (!interfaces.isEmpty()) {
            return interfaces.getFirst().ipv4Address().getHostAddress();
        }
        return "127.0.0.1";
    }

    /**
     * Returns deduplicated UDP broadcast targets including {@code 255.255.255.255}
     * and all active IPv4 subnet directed broadcast addresses (e.g. {@code 192.168.1.255}),
     * which route more reliably than limited broadcast on macOS and multi-NIC Windows hosts.
     */
    public static List<InetAddress> listBroadcastAddresses() {
        Set<InetAddress> targets = new LinkedHashSet<>();
        for (LanInterfaceInfo info : listActiveIpv4LanInterfaces()) {
            if (info.broadcastAddress() != null) {
                targets.add(info.broadcastAddress());
            }
        }
        try {
            targets.add(InetAddress.getByName("255.255.255.255"));
        } catch (UnknownHostException ignored) {
            // 255.255.255.255 is a literal IPv4 address and always resolves
        }
        return List.copyOf(targets);
    }

    private static boolean isUsableInterface(NetworkInterface ni) {
        try {
            return ni.isUp() && !ni.isLoopback() && !ni.isPointToPoint();
        } catch (SocketException ex) {
            return false;
        }
    }

    private static boolean isLikelyVirtualInterface(NetworkInterface ni) {
        if (ni.isVirtual()) {
            return true;
        }
        String combined = ((ni.getName() != null ? ni.getName() : "") + " "
                + (ni.getDisplayName() != null ? ni.getDisplayName() : ""))
                .toLowerCase(Locale.ROOT);
        for (String hint : VIRTUAL_INTERFACE_HINTS) {
            if (combined.contains(hint)) {
                return true;
            }
        }
        return false;
    }
}
