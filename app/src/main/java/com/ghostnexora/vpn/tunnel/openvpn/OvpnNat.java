package com.ghostnexora.vpn.tunnel.openvpn;

import java.net.Inet4Address;
import java.net.InetAddress;
import java.net.UnknownHostException;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;

/**
 * One-to-one IPv4 translation between the fixed address of the Android TUN
 * and the address assigned by the OpenVPN server, so the TUN can be created
 * before connecting and reused across reconnections. IPv6 is translated the
 * same way when the server pushes an IPv6 address; otherwise it is dropped.
 *
 * <p>It also clamps the TCP MSS so segments fit in the tunnel, and, when the
 * server pushes a DNS server, redirects queries sent to the DNS servers of the
 * TUN to it (some servers only allow their own resolver). Checksums are
 * updated incrementally (RFC 1624). Packets are modified in place.</p>
 */
public final class OvpnNat {
    private static final int TCP = 6;
    private static final int UDP = 17;

    private final int virtualAddress;
    private final int tunnelAddress;
    private final int dnsTarget;
    private final Set<Integer> dnsSources = new HashSet<>();
    private final Map<Integer, Integer> dnsOriginal = new ConcurrentHashMap<>();
    private final int mssLimit;
    private final byte[] virtual6;
    private final byte[] tunnel6;

    public OvpnNat(String virtualAddress, String tunnelAddress, String pushedDns, List<String> tunDnsServers, int mssLimit)
            throws UnknownHostException {
        this(virtualAddress, tunnelAddress, pushedDns, tunDnsServers, mssLimit, null, null);
    }

    /**
     * @param virtual6 IPv6 address of the TUN, or null when IPv6 is not routed
     * @param tunnel6  IPv6 address pushed by the server (ifconfig-ipv6, prefix allowed), or null
     */
    public OvpnNat(String virtualAddress, String tunnelAddress, String pushedDns, List<String> tunDnsServers,
                   int mssLimit, String virtual6, String tunnel6) throws UnknownHostException {
        this.virtual6 = virtual6 != null && tunnel6 != null ? ipv6(virtual6) : null;
        this.tunnel6 = virtual6 != null && tunnel6 != null ? ipv6(tunnel6) : null;
        this.virtualAddress = ipv4(virtualAddress);
        this.tunnelAddress = ipv4(tunnelAddress);
        int dns = 0;
        if (pushedDns != null) {
            try {
                dns = ipv4(pushedDns);
            } catch (UnknownHostException ignored) {
                dns = 0;
            }
        }
        this.dnsTarget = dns;
        if (dns != 0 && tunDnsServers != null) {
            for (String server : tunDnsServers) {
                try {
                    int address = ipv4(server);
                    if (address != dns) dnsSources.add(address);
                } catch (UnknownHostException ignored) {
                    // IPv6 or invalid entries are not redirected
                }
            }
        }
        this.mssLimit = mssLimit;
    }

    /** True when IPv6 packets are translated instead of dropped. */
    public boolean routesIpv6() {
        return tunnel6 != null;
    }

    private static byte[] ipv6(String value) throws UnknownHostException {
        String address = value.trim();
        int slash = address.indexOf('/');
        if (slash >= 0) address = address.substring(0, slash);
        byte[] bytes = InetAddress.getByName(address).getAddress();
        if (bytes.length != 16) throw new UnknownHostException("not IPv6: " + value);
        return bytes;
    }

    private static int ipv4(String value) throws UnknownHostException {
        InetAddress address = InetAddress.getByName(value.trim());
        if (!(address instanceof Inet4Address)) throw new UnknownHostException("not IPv4: " + value);
        byte[] b = address.getAddress();
        return ((b[0] & 0xFF) << 24) | ((b[1] & 0xFF) << 16) | ((b[2] & 0xFF) << 8) | (b[3] & 0xFF);
    }

    /** TUN → server. Returns false when the packet must be dropped. */
    public boolean outbound(byte[] p, int off, int len) {
        if (len >= 40 && ((p[off] & 0xF0) >>> 4) == 6) return outbound6(p, off, len);
        if (!isIpv4(p, off, len)) return false;
        int ihl = (p[off] & 0x0F) * 4;
        if (getInt(p, off + 12) == virtualAddress) replaceAddress(p, off, len, 12, tunnelAddress);
        else if (getInt(p, off + 12) != tunnelAddress) return false;
        int protocol = p[off + 9] & 0xFF;
        if (firstFragment(p, off) && (protocol == TCP || protocol == UDP) && len >= ihl + 8) {
            int sourcePort = getShort(p, off + ihl);
            int destinationPort = getShort(p, off + ihl + 2);
            int destination = getInt(p, off + 16);
            if (destinationPort == 53 && dnsSources.contains(destination)) {
                dnsOriginal.put((protocol << 16) | sourcePort, destination);
                replaceAddress(p, off, len, 16, dnsTarget);
            }
            if (protocol == TCP) clampMss(p, off, len, ihl);
        }
        return true;
    }

    /** Server → TUN. Returns false when the packet must be dropped. */
    public boolean inbound(byte[] p, int off, int len) {
        if (len >= 40 && ((p[off] & 0xF0) >>> 4) == 6) return inbound6(p, off, len);
        if (!isIpv4(p, off, len)) return false;
        if (getInt(p, off + 16) != tunnelAddress) return false;
        replaceAddress(p, off, len, 16, virtualAddress);
        int ihl = (p[off] & 0x0F) * 4;
        int protocol = p[off + 9] & 0xFF;
        if (firstFragment(p, off) && (protocol == TCP || protocol == UDP) && len >= ihl + 8) {
            int sourcePort = getShort(p, off + ihl);
            int destinationPort = getShort(p, off + ihl + 2);
            if (sourcePort == 53 && getInt(p, off + 12) == dnsTarget) {
                Integer original = dnsOriginal.get((protocol << 16) | destinationPort);
                if (original != null) replaceAddress(p, off, len, 12, original);
            }
            if (protocol == TCP) clampMss(p, off, len, ihl);
        }
        return true;
    }

    private boolean outbound6(byte[] p, int off, int len) {
        if (tunnel6 == null) return false;
        if (equals16(p, off + 8, virtual6)) {
            replace6(p, off, len, 8, tunnel6);
        } else if (!equals16(p, off + 8, tunnel6)) {
            return false;
        }
        clampMss6(p, off, len);
        return true;
    }

    private boolean inbound6(byte[] p, int off, int len) {
        if (tunnel6 == null || !equals16(p, off + 24, tunnel6)) return false;
        replace6(p, off, len, 24, virtual6);
        clampMss6(p, off, len);
        return true;
    }

    private static boolean equals16(byte[] p, int offset, byte[] address) {
        for (int i = 0; i < 16; i++) if (p[offset + i] != address[i]) return false;
        return true;
    }

    /**
     * Offset of the TCP/UDP/ICMPv6 header after the extension headers, or -1
     * when there is none (non-first fragment or unknown header). The protocol
     * is returned in {@code protocol[0]}.
     */
    private static int transport6(byte[] p, int off, int len, int[] protocol) {
        int next = p[off + 6] & 0xFF;
        int cursor = off + 40;
        int end = off + len;
        for (int guard = 0; guard < 8; guard++) {
            switch (next) {
                case TCP:
                case UDP:
                case 58:
                    protocol[0] = next;
                    return cursor < end ? cursor : -1;
                case 0:
                case 43:
                case 60:
                    if (cursor + 8 > end) return -1;
                    next = p[cursor] & 0xFF;
                    cursor += ((p[cursor + 1] & 0xFF) + 1) * 8;
                    break;
                case 44:
                    if (cursor + 8 > end) return -1;
                    if ((((p[cursor + 2] & 0xFF) << 5) | ((p[cursor + 3] & 0xF8) >>> 3)) != 0) return -1;
                    next = p[cursor] & 0xFF;
                    cursor += 8;
                    break;
                default:
                    return -1;
            }
        }
        return -1;
    }

    /** Rewrites the IPv6 source (8) or destination (24) address and fixes the transport checksum. */
    private static void replace6(byte[] p, int off, int len, int field, byte[] address) {
        int[] protocol = new int[1];
        int transport = transport6(p, off, len, protocol);
        int sumOffset = -1;
        if (transport >= 0) {
            if (protocol[0] == TCP && transport + 18 <= off + len) sumOffset = transport + 16;
            else if (protocol[0] == UDP && transport + 8 <= off + len) sumOffset = transport + 6;
            else if (protocol[0] == 58 && transport + 4 <= off + len) sumOffset = transport + 2;
        }
        int sum = sumOffset >= 0 ? getShort(p, sumOffset) : 0;
        for (int i = 0; i < 16; i += 2) {
            int oldWord = getShort(p, off + field + i);
            int newWord = ((address[i] & 0xFF) << 8) | (address[i + 1] & 0xFF);
            if (sumOffset >= 0) sum = adjust(sum, oldWord, newWord);
            putShort(p, off + field + i, newWord);
        }
        if (sumOffset >= 0) {
            if (protocol[0] == UDP && sum == 0) sum = 0xFFFF;
            putShort(p, sumOffset, sum);
        }
    }

    private void clampMss6(byte[] p, int off, int len) {
        int[] protocol = new int[1];
        int transport = transport6(p, off, len, protocol);
        if (transport < 0 || protocol[0] != TCP) return;
        clampTcp(p, transport, off + len, mssLimit - 20);
    }

    private static boolean isIpv4(byte[] p, int off, int len) {
        if (len < 20 || ((p[off] & 0xF0) >>> 4) != 4) return false;
        int ihl = (p[off] & 0x0F) * 4;
        return ihl >= 20 && ihl <= len;
    }

    private static boolean firstFragment(byte[] p, int off) {
        return (((p[off + 6] & 0x1F) << 8) | (p[off + 7] & 0xFF)) == 0;
    }

    /** Rewrites the source (12) or destination (16) address and fixes the IP and TCP/UDP checksums. */
    static void replaceAddress(byte[] p, int off, int len, int field, int address) {
        int old = getInt(p, off + field);
        if (old == address) return;
        int oldHigh = old >>> 16;
        int oldLow = old & 0xFFFF;
        int newHigh = address >>> 16;
        int newLow = address & 0xFFFF;
        putInt(p, off + field, address);
        int ipSum = getShort(p, off + 10);
        ipSum = adjust(adjust(ipSum, oldHigh, newHigh), oldLow, newLow);
        putShort(p, off + 10, ipSum);
        if (!firstFragment(p, off)) return;
        int ihl = (p[off] & 0x0F) * 4;
        int protocol = p[off + 9] & 0xFF;
        int sumOffset;
        if (protocol == TCP && len >= ihl + 18) {
            sumOffset = off + ihl + 16;
        } else if (protocol == UDP && len >= ihl + 8) {
            sumOffset = off + ihl + 6;
            if (getShort(p, sumOffset) == 0) return; // no UDP checksum
        } else {
            return;
        }
        int sum = adjust(adjust(getShort(p, sumOffset), oldHigh, newHigh), oldLow, newLow);
        if (protocol == UDP && sum == 0) sum = 0xFFFF;
        putShort(p, sumOffset, sum);
    }

    private void clampMss(byte[] p, int off, int len, int ihl) {
        if (len < ihl + 20) return;
        clampTcp(p, off + ihl, off + len, mssLimit);
    }

    /** Lowers the MSS option of a TCP SYN starting at {@code tcp} to {@code limit}. */
    private static void clampTcp(byte[] p, int tcp, int packetEnd, int limit) {
        if (limit <= 0 || tcp + 20 > packetEnd) return;
        if ((p[tcp + 13] & 0x02) == 0) return; // SYN only
        int headerLength = ((p[tcp + 12] & 0xF0) >>> 4) * 4;
        int end = Math.min(packetEnd, tcp + headerLength);
        int cursor = tcp + 20;
        while (cursor < end) {
            int kind = p[cursor] & 0xFF;
            if (kind == 0) return;
            if (kind == 1) {
                cursor++;
                continue;
            }
            if (cursor + 1 >= end) return;
            int length = p[cursor + 1] & 0xFF;
            if (length < 2) return;
            if (kind == 2 && length == 4 && cursor + 4 <= end) {
                int mss = getShort(p, cursor + 2);
                if (mss > limit) {
                    putShort(p, cursor + 2, limit);
                    putShort(p, tcp + 16, adjust(getShort(p, tcp + 16), mss, limit));
                }
                return;
            }
            cursor += length;
        }
    }

    /** RFC 1624: HC' = ~(~HC + ~m + m'). */
    static int adjust(int checksum, int oldWord, int newWord) {
        int sum = (~checksum & 0xFFFF) + (~oldWord & 0xFFFF) + newWord;
        sum = (sum & 0xFFFF) + (sum >>> 16);
        sum = (sum & 0xFFFF) + (sum >>> 16);
        return ~sum & 0xFFFF;
    }

    static int getShort(byte[] p, int offset) {
        return ((p[offset] & 0xFF) << 8) | (p[offset + 1] & 0xFF);
    }

    static void putShort(byte[] p, int offset, int value) {
        p[offset] = (byte) (value >>> 8);
        p[offset + 1] = (byte) value;
    }

    static int getInt(byte[] p, int offset) {
        return ((p[offset] & 0xFF) << 24) | ((p[offset + 1] & 0xFF) << 16)
                | ((p[offset + 2] & 0xFF) << 8) | (p[offset + 3] & 0xFF);
    }

    static void putInt(byte[] p, int offset, int value) {
        p[offset] = (byte) (value >>> 24);
        p[offset + 1] = (byte) (value >>> 16);
        p[offset + 2] = (byte) (value >>> 8);
        p[offset + 3] = (byte) value;
    }
}
