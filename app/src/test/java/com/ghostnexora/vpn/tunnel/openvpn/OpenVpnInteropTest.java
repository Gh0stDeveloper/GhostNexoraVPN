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

    static File clients() {
        String dir = System.getenv("OVPN_INTEROP_DIR");
        assumeTrue("OVPN_INTEROP_DIR not set", dir != null && !dir.isEmpty());
        return new File(dir, "clients");
    }

    private static void run(String name, long stayConnectedMs) throws Exception {
        File dir = clients();
        String text = new String(Files.readAllBytes(new File(dir, name + ".ovpn").toPath()), StandardCharsets.UTF_8);
        String gateway = new String(Files.readAllBytes(new File(dir, name + ".gateway").toPath()),
                StandardCharsets.UTF_8).trim();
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
            OvpnPushReply reply = session.connect(30_000);
            assertNotNull(reply.localAddress);
            System.out.println(name + " pushed " + reply.options);
            InetAddress local = InetAddress.getByName(reply.localAddress);
            InetAddress target = InetAddress.getByName(gateway);
            int sequence = 1;
            assertTrue(name + ": no ICMP reply", ping(session, received, local, target, sequence++));
            long until = System.currentTimeMillis() + stayConnectedMs;
            while (System.currentTimeMillis() < until) {
                Thread.sleep(2_000);
                assertTrue(name + ": session dropped: " + session.failure(), session.isAlive());
                assertTrue(name + ": no ICMP reply after " + (sequence - 1) + " pings",
                        ping(session, received, local, target, sequence++));
            }
        }
    }

    private static boolean ping(OvpnSession session, BlockingQueue<byte[]> received,
                                InetAddress local, InetAddress target, int sequence) throws InterruptedException {
        byte[] request = icmpEcho(local.getAddress(), target.getAddress(), 0x4e58, sequence);
        for (int attempt = 0; attempt < 3; attempt++) {
            session.sendPacket(request, 0, request.length);
            long deadline = System.currentTimeMillis() + 3_000;
            while (System.currentTimeMillis() < deadline) {
                byte[] packet = received.poll(200, TimeUnit.MILLISECONDS);
                if (packet != null && isEchoReply(packet, sequence)) return true;
            }
        }
        return false;
    }

    static byte[] icmpEcho(byte[] source, byte[] destination, int identifier, int sequence) {
        byte[] payload = "nexora-openvpn-interop-test-0123".getBytes(StandardCharsets.US_ASCII);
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
