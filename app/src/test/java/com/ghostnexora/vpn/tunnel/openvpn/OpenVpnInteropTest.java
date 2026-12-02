package com.ghostnexora.vpn.tunnel.openvpn;

import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertTrue;
import static org.junit.Assume.assumeTrue;

import java.io.File;
import java.io.IOException;
import java.net.DatagramSocket;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.net.Socket;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.concurrent.BlockingQueue;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.TimeUnit;

import org.junit.Test;

/**
 * End-to-end test against reference OpenVPN 2.6 servers started by
 * scripts/openvpn-interop-server.sh. Skipped unless OVPN_INTEROP_DIR is set.
 *
 * For each client profile it connects, sends ICMP echo requests through the
 * data channel to the server tunnel address and waits for the replies. The
 * TCP profile stays connected across a server-initiated renegotiation.
 */
public class OpenVpnInteropTest {
    private static final String USER = "nexora";
    private static final String PASSWORD = "tunnel-test";

    @Test
    public void udpWithTlsCryptAndClientCertificate() throws Exception {
        run("a-udp-tls-crypt", 0);
    }

    @Test
    public void tcpWithTlsAuthPasswordChaChaAndRenegotiation() throws Exception {
        run("b-tcp-tls-auth", 35_000);
    }

    @Test
    public void udpPasswordOnlyWithCompressionFraming() throws Exception {
        run("c-udp-password", 0);
    }

    @Test
    public void udpTlsCryptV2WithCbcLzoAndIpv6() throws Exception {
        run("d-udp-tls-crypt-v2-cbc", 0);
    }

    @Test
    public void tcpThroughHttpProxyWithCbcAndLz4() throws Exception {
        run("e-tcp-http-proxy-cbc", 0);
    }

    @Test
    public void tcpWithCustomPayloadThroughProxy() throws Exception {
        String text = read("e-tcp-http-proxy-cbc.ovpn");
        StringBuilder withoutProxy = new StringBuilder();
        for (String line : text.split("\n")) {
            if (!line.startsWith("http-proxy")) withoutProxy.append(line).append('\n');
        }
        String gateway = read("e-tcp-http-proxy-cbc.gateway").trim();
        run("e-payload", withoutProxy.toString(), gateway, 0, session -> session.setTransportOptions(
                new OvpnConfig.Proxy(true, "127.0.0.1", 18080, null, null, null, null, null),
                (host, port) -> java.util.Collections.singletonList(new OvpnProxy.Step(
                        ("CONNECT " + host + ":" + port + " HTTP/1.1\r\nHost: " + host + ":" + port
                                + "\r\nProxy-Authorization: Basic cHJveHk6c2VjcmV0\r\nX-Nexora: interop\r\n\r\n")
                                .getBytes(StandardCharsets.US_ASCII), 0))));
    }

    interface Customizer {
        void apply(OvpnSession session);
    }

    private static String read(String file) throws IOException {
        return new String(Files.readAllBytes(new File(clients(), file).toPath()), StandardCharsets.UTF_8);
    }

    static File clients() {
        String dir = System.getenv("OVPN_INTEROP_DIR");
        assumeTrue("OVPN_INTEROP_DIR not set", dir != null && !dir.isEmpty());
        return new File(dir, "clients");
    }

    private static void run(String name, long stayConnectedMs) throws Exception {
        run(name, read(name + ".ovpn"), read(name + ".gateway").trim(), stayConnectedMs, null);
    }

    private static void run(String name, String text, String gateway, long stayConnectedMs, Customizer customizer)
            throws Exception {
        File gateway6File = new File(clients(), name + ".gateway6");
        String gateway6 = gateway6File.exists() ? read(name + ".gateway6").trim() : null;
        OvpnConfig config = OvpnConfig.parse(text);
        BlockingQueue<byte[]> received = new LinkedBlockingQueue<>();
        OvpnSession.Listener listener = new OvpnSession.Listener() {
            @Override
            public void onStatus(String message) {
                System.out.println(name + " " + message);
            }

            @Override
            public void onPacket(byte[] packet, int offset, int length) {
                byte[] copy = new byte[length];
                System.arraycopy(packet, offset, copy, 0, length);
                received.add(copy);
            }
        };
        try (OvpnSession session = new OvpnSession(config, USER, PASSWORD, plainSockets(), listener)) {
            if (customizer != null) customizer.apply(session);
            OvpnPushReply reply = session.connect(30_000);
            assertNotNull(reply.localAddress);
            System.out.println(name + " pushed " + reply.options);
            InetAddress local = InetAddress.getByName(reply.localAddress);
            InetAddress target = InetAddress.getByName(gateway);
            int sequence = 1;
            assertTrue(name + ": no ICMP reply", ping(session, received, local, target, sequence++, SHORT));
            // Large, highly compressible payload: compressing servers answer with compressed packets.
            assertTrue(name + ": no reply to a large ping", ping(session, received, local, target, sequence++, LARGE));
            if (config.compression == OvpnConfig.Compression.LZO || text.contains("lz4")) {
                assertTrue(name + ": the server reply was not compressed", session.decompressedPackets() > 0);
            }
            if (gateway6 != null) {
                assertNotNull(name + ": no IPv6 address pushed", reply.ipv6Address);
                InetAddress local6 = InetAddress.getByName(reply.ipv6Address.split("/")[0]);
                InetAddress target6 = InetAddress.getByName(gateway6);
                assertTrue(name + ": no ICMPv6 reply", ping6(session, received, local6, target6, sequence++));
                System.out.println(name + " IPV6-ROUNDTRIP-OK");
            }
            long until = System.currentTimeMillis() + stayConnectedMs;
            while (System.currentTimeMillis() < until) {
                Thread.sleep(2_000);
                assertTrue(name + ": session dropped: " + session.failure(), session.isAlive());
                assertTrue(name + ": no ICMP reply after " + (sequence - 1) + " pings",
                        ping(session, received, local, target, sequence++, SHORT));
            }
        }
    }

    private static final byte[] SHORT = "nexora-openvpn-interop-test-0123".getBytes(StandardCharsets.US_ASCII);
    private static final byte[] LARGE = new byte[1200];

    private static boolean ping(OvpnSession session, BlockingQueue<byte[]> received,
                                InetAddress local, InetAddress target, int sequence, byte[] payload)
            throws InterruptedException {
        byte[] request = icmpEcho(local.getAddress(), target.getAddress(), 0x4e58, sequence, payload);
        for (int attempt = 0; attempt < 3; attempt++) {
            session.sendPacket(request, 0, request.length);
            long deadline = System.currentTimeMillis() + 3_000;
            while (System.currentTimeMillis() < deadline) {
                byte[] packet = received.poll(200, TimeUnit.MILLISECONDS);
                if (packet != null && isEchoReply(packet, sequence)) {
                    int headerLength = (packet[0] & 0x0F) * 4;
                    if (packet.length != headerLength + 8 + payload.length) return false;
                    if (checksum(packet, headerLength, packet.length - headerLength) != 0) return false;
                    return true;
                }
            }
        }
        return false;
    }

    private static boolean ping6(OvpnSession session, BlockingQueue<byte[]> received,
                                 InetAddress local, InetAddress target, int sequence) throws InterruptedException {
        byte[] payload = SHORT;
        byte[] packet = new byte[40 + 8 + payload.length];
        packet[0] = 0x60;
        int icmpLength = 8 + payload.length;
        packet[4] = (byte) (icmpLength >> 8);
        packet[5] = (byte) icmpLength;
        packet[6] = 58;
        packet[7] = 64;
        System.arraycopy(local.getAddress(), 0, packet, 8, 16);
        System.arraycopy(target.getAddress(), 0, packet, 24, 16);
        packet[40] = (byte) 128;
        packet[44] = 0x4e;
        packet[45] = 0x58;
        packet[46] = (byte) (sequence >> 8);
        packet[47] = (byte) sequence;
        System.arraycopy(payload, 0, packet, 48, payload.length);
        int sum = icmp6Checksum(packet);
        packet[42] = (byte) (sum >> 8);
        packet[43] = (byte) sum;
        for (int attempt = 0; attempt < 3; attempt++) {
            session.sendPacket(packet, 0, packet.length);
            long deadline = System.currentTimeMillis() + 3_000;
            while (System.currentTimeMillis() < deadline) {
                byte[] reply = received.poll(200, TimeUnit.MILLISECONDS);
                if (reply != null && reply.length >= 48 && (reply[0] >> 4 & 0x0F) == 6 && reply[6] == 58
                        && (reply[40] & 0xFF) == 129
                        && (((reply[46] & 0xFF) << 8) | (reply[47] & 0xFF)) == sequence) {
                    return icmp6Checksum(reply) == 0;
                }
            }
        }
        return false;
    }

    static int icmp6Checksum(byte[] packet) {
        int length = packet.length - 40;
        byte[] pseudo = new byte[40 + length];
        System.arraycopy(packet, 8, pseudo, 0, 32);
        pseudo[34] = (byte) (length >> 8);
        pseudo[35] = (byte) length;
        pseudo[39] = 58;
        System.arraycopy(packet, 40, pseudo, 40, length);
        byte[] copy = pseudo.clone();
        return checksum(copy, 0, copy.length);
    }

    static byte[] icmpEcho(byte[] source, byte[] destination, int identifier, int sequence) {
        return icmpEcho(source, destination, identifier, sequence, SHORT);
    }

    static byte[] icmpEcho(byte[] source, byte[] destination, int identifier, int sequence, byte[] payload) {
        byte[] packet = new byte[20 + 8 + payload.length];
        packet[0] = 0x45;
        packet[2] = (byte) (packet.length >> 8);
        packet[3] = (byte) packet.length;
        packet[8] = 64;
        packet[9] = 1;
        System.arraycopy(source, 0, packet, 12, 4);
        System.arraycopy(destination, 0, packet, 16, 4);
        int ipSum = checksum(packet, 0, 20);
        packet[10] = (byte) (ipSum >> 8);
        packet[11] = (byte) ipSum;
        packet[20] = 8;
        packet[24] = (byte) (identifier >> 8);
        packet[25] = (byte) identifier;
        packet[26] = (byte) (sequence >> 8);
        packet[27] = (byte) sequence;
        System.arraycopy(payload, 0, packet, 28, payload.length);
        int icmpSum = checksum(packet, 20, packet.length - 20);
        packet[22] = (byte) (icmpSum >> 8);
        packet[23] = (byte) icmpSum;
        return packet;
    }

    private static boolean isEchoReply(byte[] packet, int sequence) {
        if (packet.length < 28 || (packet[0] >> 4) != 4 || packet[9] != 1) return false;
        int headerLength = (packet[0] & 0x0F) * 4;
        int seq = ((packet[headerLength + 6] & 0xFF) << 8) | (packet[headerLength + 7] & 0xFF);
        return packet[headerLength] == 0 && seq == sequence;
    }

    static int checksum(byte[] data, int offset, int length) {
        long sum = 0;
        for (int i = 0; i < length - 1; i += 2) {
            sum += ((data[offset + i] & 0xFF) << 8) | (data[offset + i + 1] & 0xFF);
        }
        if ((length & 1) != 0) sum += (data[offset + length - 1] & 0xFF) << 8;
        while ((sum >> 16) != 0) sum = (sum & 0xFFFF) + (sum >> 16);
        return (int) (~sum & 0xFFFF);
    }

    static OvpnSession.SocketFactory plainSockets() {
        return new OvpnSession.SocketFactory() {
            @Override
            public DatagramSocket udp(InetSocketAddress remote) throws IOException {
                DatagramSocket socket = new DatagramSocket();
                socket.connect(remote);
                socket.setSoTimeout(500);
                return socket;
            }

            @Override
            public Socket tcp(String host, int port, int timeoutMs) throws IOException {
                Socket socket = new Socket();
                socket.connect(new InetSocketAddress(host, port), timeoutMs);
                return socket;
            }

            @Override
            public InetAddress[] resolve(String host) throws IOException {
                return InetAddress.getAllByName(host);
            }
        };
    }
}
