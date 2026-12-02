package com.ghostnexora.vpn.tunnel.openvpn;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Locale;

/** Options pushed by the server in one or more PUSH_REPLY messages. */
public final class OvpnPushReply {
    public final List<String> options;
    public final String localAddress;
    public final String netmaskOrPeer;
    public final String gateway;
    public final List<String> dnsServers;
    public final int peerId;
    public final String cipher;
    public final int pingSeconds;
    public final int pingRestartSeconds;
    public final OvpnConfig.Compression compression;
    public final String authToken;
    public final String ipv6Address;
    public final String topology;

    private OvpnPushReply(List<String> options) {
        this.options = Collections.unmodifiableList(options);
        String local = null;
        String mask = null;
        String gw = null;
        List<String> dns = new ArrayList<>();
        int peer = -1;
        String pushedCipher = null;
        int ping = 0;
        int pingRestart = 0;
        OvpnConfig.Compression comp = null;
        String token = null;
        String v6 = null;
        String topo = "net30";
        for (String option : options) {
            String[] parts = option.trim().split("\\s+");
            if (parts.length == 0) continue;
            String name = parts[0].toLowerCase(Locale.US);
            switch (name) {
                case "ifconfig":
                    if (parts.length > 2) {
                        local = parts[1];
                        mask = parts[2];
                    }
                    break;
                case "ifconfig-ipv6":
                    if (parts.length > 1) v6 = parts[1];
                    break;
                case "route-gateway":
                    if (parts.length > 1) gw = parts[1];
                    break;
                case "dhcp-option":
                    if (parts.length > 2 && parts[1].equalsIgnoreCase("DNS")) dns.add(parts[2]);
                    break;
                case "peer-id":
                    peer = parseInt(parts, -1);
                    break;
                case "cipher":
                    if (parts.length > 1) pushedCipher = OvpnConfig.normalizeCipher(parts[1]);
                    break;
                case "ping":
                    ping = parseInt(parts, 0);
                    break;
                case "ping-restart":
                    pingRestart = parseInt(parts, 0);
                    break;
                case "comp-lzo":
                    comp = OvpnConfig.Compression.LZO;
                    break;
                case "compress": {
                    String algorithm = parts.length > 1 ? parts[1].toLowerCase(Locale.US) : "";
                    if (algorithm.endsWith("-v2")) comp = OvpnConfig.Compression.V2;
                    else if (algorithm.equals("lzo")) comp = OvpnConfig.Compression.LZO;
                    else comp = OvpnConfig.Compression.V1;
                    break;
                }
                case "auth-token":
                    if (parts.length > 1) token = parts[1];
                    break;
                case "topology":
                    if (parts.length > 1) topo = parts[1].toLowerCase(Locale.US);
                    break;
                default:
                    break;
            }
        }
        localAddress = local;
        netmaskOrPeer = mask;
        gateway = gw != null ? gw : ("subnet".equals(topo) ? null : mask);
        dnsServers = Collections.unmodifiableList(dns);
        peerId = peer;
        cipher = pushedCipher;
        pingSeconds = ping;
        pingRestartSeconds = pingRestart;
        compression = comp;
        authToken = token;
        ipv6Address = v6;
        topology = topo;
    }

    private static int parseInt(String[] parts, int fallback) {
        if (parts.length < 2) return fallback;
        try {
            return Integer.parseInt(parts[1]);
        } catch (NumberFormatException error) {
            return fallback;
        }
    }

    /** Accumulates PUSH_REPLY messages until the last one of a continuation sequence. */
    static final class Collector {
        private final List<String> options = new ArrayList<>();

        /** Returns the complete reply, or null when more continuation messages are expected. */
        OvpnPushReply add(String message) {
            String body = message.startsWith("PUSH_REPLY") ? message.substring("PUSH_REPLY".length()) : message;
            boolean more = false;
            for (String option : body.split(",")) {
                String trimmed = option.trim();
                if (trimmed.isEmpty()) continue;
                if (trimmed.startsWith("push-continuation")) {
                    more = trimmed.endsWith("2");
                    continue;
                }
                options.add(trimmed);
            }
            return more ? null : new OvpnPushReply(new ArrayList<>(options));
        }
    }
}
