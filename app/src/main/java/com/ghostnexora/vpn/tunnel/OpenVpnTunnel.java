package com.ghostnexora.vpn.tunnel;

import android.os.ParcelFileDescriptor;
import android.system.ErrnoException;
import android.system.Os;
import android.system.OsConstants;
import android.system.StructPollfd;

import com.ghostnexora.vpn.data.model.NetworkPreferences;
import com.ghostnexora.vpn.data.model.VpnProfile;
import com.ghostnexora.vpn.tunnel.openvpn.OvpnConfig;
import com.ghostnexora.vpn.tunnel.openvpn.OvpnException;
import com.ghostnexora.vpn.tunnel.openvpn.OvpnNat;
import com.ghostnexora.vpn.tunnel.openvpn.OvpnProxy;
import com.ghostnexora.vpn.tunnel.openvpn.OvpnPushReply;
import com.ghostnexora.vpn.util.PayloadAction;
import com.ghostnexora.vpn.util.PayloadContext;
import com.ghostnexora.vpn.util.PayloadEngine;
import com.ghostnexora.vpn.util.PayloadPlan;
import com.ghostnexora.vpn.tunnel.openvpn.OvpnSession;

import java.io.Closeable;
import java.io.FileDescriptor;
import java.io.IOException;
import java.io.InterruptedIOException;
import java.net.DatagramSocket;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.net.Socket;
import java.security.SecureRandom;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicLong;
import java.util.concurrent.atomic.AtomicReference;

import kotlin.Unit;
import kotlin.jvm.functions.Function1;

/**
 * OpenVPN data plane for Android: an {@link OvpnSession} plus the packet pump
 * between the VPN TUN and the session.
 *
 * <p>The TUN keeps its fixed address (10.20.0.2); {@link OvpnNat} translates
 * it to the address assigned by the server, so reconnections reuse the same
 * TUN. Only IPv4 is forwarded in this phase; IPv6 packets are dropped.</p>
 */
public final class OpenVpnTunnel implements Closeable {
    public static final String TUN_ADDRESS = "10.20.0.2";
    public static final String TUN_ADDRESS6 = "fd00:20::2";
    private static final int MSS_LIMIT = 1360;
    private static final int MAX_PACKET = 32_767;

    private final VpnProfile profile;
    private final Function1<? super String, Unit> onStatus;
    private final PhysicalNetworkSocketConnector connector;
    private final NetworkPreferences preferences;
    private final AtomicLong sentMark = new AtomicLong();
    private final AtomicLong receivedMark = new AtomicLong();
    private final AtomicReference<Probe> probe = new AtomicReference<>();
    private OvpnSession session;
    private OvpnNat nat;
    private ParcelFileDescriptor tun;
    private FileDescriptor tunFd;
    private Thread reader;
    private volatile boolean closed;
    private String tunnelAddress;
    private List<String> pushedDns = new ArrayList<>();

    OpenVpnTunnel(VpnProfile profile, NetworkPreferences preferences,
                  PhysicalNetworkSocketConnector connector, Function1<? super String, Unit> onStatus) {
        this.profile = profile;
        this.preferences = preferences;
        this.connector = connector;
        this.onStatus = onStatus;
    }

    /** Connects the session; with {@code tunFd >= 0} also starts forwarding packets from the TUN. */
    void start(int tunFd) {
        OvpnConfig config;
        try {
            config = OvpnConfig.parse(profile.getPayload());
        } catch (OvpnException error) {
            throw new IllegalArgumentException(error.getMessage(), error);
        }
        for (String warning : config.warnings) status("[OPENVPN] Aviso · " + warning);
        session = new OvpnSession(config, profile.getUsername(), profile.getPassword(), sockets(), new OvpnSession.Listener() {
            @Override
            public void onStatus(String message) {
                status(message);
            }

            @Override
            public void onPacket(byte[] packet, int offset, int length) {
                deliver(packet, offset, length);
            }
        });
        session.setTransportOptions(proxyOverride(), payloadSource());
        OvpnPushReply reply;
        try {
            reply = session.connect(45_000L);
        } catch (OvpnException error) {
            session.close();
            throw new IllegalStateException(error.getMessage(), error);
        }
        tunnelAddress = reply.localAddress;
        pushedDns = new ArrayList<>(reply.dnsServers);
        boolean ipv6 = reply.ipv6Address != null && preferences.getIpMode().getCapturesIpv6();
        if (reply.ipv6Address != null && !ipv6) {
            status("[OPENVPN] El servidor asignó IPv6, pero el modo de red actual solo enruta IPv4");
        }
        try {
            nat = new OvpnNat(TUN_ADDRESS, tunnelAddress, pushedDns.isEmpty() ? null : pushedDns.get(0),
                    preferences.dnsServers(), MSS_LIMIT, ipv6 ? TUN_ADDRESS6 : null, ipv6 ? reply.ipv6Address : null);
        } catch (IOException error) {
            session.close();
            throw new IllegalStateException("Dirección asignada por el servidor no válida: " + tunnelAddress, error);
        }
        if (!pushedDns.isEmpty()) status("[DNS] DNS del servidor OpenVPN · " + String.join(", ", pushedDns));
        if (tunFd >= 0) startReader(tunFd);
    }

    /** Proxy configured in the app for this profile; it replaces the one in the .ovpn file. */
    private OvpnConfig.Proxy proxyOverride() {
        String host = profile.getProxy().getHost().trim();
        int port = profile.getProxy().getPort();
        if (host.isEmpty() || port < 1 || port > 65_535) return null;
        boolean socks = profile.getProxy().getType().toLowerCase(java.util.Locale.US).startsWith("socks");
        return new OvpnConfig.Proxy(!socks, host, port, null, "1.1", null, null, null);
    }

    /** Custom HTTP payload rendered with the app payload engine. */
    private OvpnProxy.PayloadSource payloadSource() {
        String raw = profile.getTransportPayload();
        if (raw == null || raw.trim().isEmpty()) return null;
        return (host, port) -> {
            PayloadPlan plan = PayloadEngine.INSTANCE.compile(raw, new PayloadContext(
                    host, port, host, profile.getProxy().getHost(), profile.getProxy().getPort()), null);
            List<OvpnProxy.Step> steps = new ArrayList<>();
            for (PayloadAction action : plan.getActions()) {
                if (action instanceof PayloadAction.Send) {
                    steps.add(new OvpnProxy.Step(((PayloadAction.Send) action).getText()
                            .getBytes(java.nio.charset.StandardCharsets.UTF_8), 0));
                } else if (action instanceof PayloadAction.Delay) {
                    steps.add(new OvpnProxy.Step(null, ((PayloadAction.Delay) action).getMillis()));
                }
            }
            return steps;
        };
    }

    private OvpnSession.SocketFactory sockets() {
        return new OvpnSession.SocketFactory() {
            @Override
            public DatagramSocket udp(InetSocketAddress remote) throws IOException {
                return connector.datagram(remote);
            }

            @Override
            public Socket tcp(String host, int port, int timeoutMs) throws IOException {
                return connector.connect(host, port, timeoutMs);
            }

            @Override
            public InetAddress[] resolve(String host) throws IOException {
                return connector.resolveAll(host);
            }
        };
    }

    private void startReader(int fd) {
        try {
            tun = ParcelFileDescriptor.fromFd(fd);
        } catch (IOException error) {
            throw new IllegalStateException("No se pudo usar la interfaz TUN", error);
        }
        tunFd = tun.getFileDescriptor();
        reader = new Thread(this::readLoop, "openvpn-tun");
        reader.setDaemon(true);
        reader.start();
        status("[TUN] Reenvío activo · " + TUN_ADDRESS + " ⇄ " + tunnelAddress
                + (nat.routesIpv6() ? " · IPv6 incluido" : " · solo IPv4"));
    }

    private void readLoop() {
        byte[] buffer = new byte[MAX_PACKET];
        StructPollfd[] poll = {new StructPollfd()};
        poll[0].fd = tunFd;
        poll[0].events = (short) OsConstants.POLLIN;
        while (!closed) {
            try {
                poll[0].revents = 0;
                if (Os.poll(poll, 500) <= 0 || (poll[0].revents & OsConstants.POLLIN) == 0) continue;
                int length = Os.read(tunFd, buffer, 0, buffer.length);
                if (length <= 0 || closed) continue;
                if (nat.outbound(buffer, 0, length)) session.sendPacket(buffer, 0, length);
            } catch (ErrnoException error) {
                if (error.errno == OsConstants.EINTR || error.errno == OsConstants.EAGAIN) continue;
                if (!closed) status("[TUN] ERROR · lectura de la interfaz · " + error.getMessage());
                return;
            } catch (InterruptedIOException error) {
                return;
            }
        }
    }

    private void deliver(byte[] packet, int offset, int length) {
        Probe pending = probe.get();
        if (pending != null && pending.matches(packet, offset, length)) {
            pending.result.complete(System.nanoTime());
            return;
        }
        FileDescriptor fd = tunFd;
        if (fd == null || closed || !nat.inbound(packet, offset, length)) return;
        try {
            Os.write(fd, packet, offset, length);
        } catch (ErrnoException | InterruptedIOException error) {
            // A full or closing TUN drops the packet; TCP retransmits it.
        }
    }

    boolean isAlive() {
        return !closed && session != null && session.isAlive();
    }

    String failure() {
        return session != null ? session.failure() : null;
    }

    XrayTrafficDelta drainTraffic() {
        if (session == null) return new XrayTrafficDelta();
        long received = session.bytesIn();
        long sent = session.bytesOut();
        long previousReceived = receivedMark.getAndSet(received);
        long previousSent = sentMark.getAndSet(sent);
        return new XrayTrafficDelta(received - previousReceived, sent - previousSent);
    }

    /**
     * Verifies the data plane end to end: a DNS query is sent from the tunnel
     * address straight into the session and the answer is awaited.
     */
    OutboundCheck verify() {
        List<String> resolvers = new ArrayList<>(pushedDns);
        resolvers.add("1.1.1.1");
        resolvers.add("8.8.8.8");
        IllegalStateException last = null;
        for (String resolver : resolvers) {
            try {
                long latency = probe(resolver);
                status("[NETWORK] DNS por el túnel OpenVPN respondió · " + resolver + " · " + latency + " ms");
                return new OutboundCheck(latency, "dns://" + resolver);
            } catch (IllegalStateException error) {
                last = error;
            }
        }
        throw last != null ? last : new IllegalStateException("Sin respuesta por el túnel OpenVPN");
    }

    private long probe(String resolver) {
        Probe pending;
        try {
            pending = new Probe(InetAddress.getByName(tunnelAddress).getAddress(),
                    InetAddress.getByName(resolver).getAddress());
        } catch (IOException error) {
            throw new IllegalStateException("Resolver de prueba inválido", error);
        }
        probe.set(pending);
        try {
            long started = System.nanoTime();
            for (int attempt = 0; attempt < 2; attempt++) {
                session.sendPacket(pending.packet, 0, pending.packet.length);
                try {
                    Long finished = pending.result.get(3, TimeUnit.SECONDS);
                    return Math.max(1L, TimeUnit.NANOSECONDS.toMillis(finished - started));
                } catch (java.util.concurrent.TimeoutException timeout) {
                    // retry once
                }
            }
            throw new IllegalStateException("El resolver " + resolver + " no respondió por el túnel");
        } catch (InterruptedException error) {
            Thread.currentThread().interrupt();
            throw new IllegalStateException("Verificación interrumpida", error);
        } catch (java.util.concurrent.ExecutionException error) {
            throw new IllegalStateException("Verificación fallida", error);
        } finally {
            probe.compareAndSet(pending, null);
        }
    }

    /** DNS query for "example.com" A, sent from the tunnel address to a resolver. */
    private static final class Probe {
        final byte[] packet;
        final int sourcePort;
        final int transactionId;
        final byte[] resolver;
        final CompletableFuture<Long> result = new CompletableFuture<>();

        Probe(byte[] source, byte[] resolver) {
            SecureRandom random = new SecureRandom();
            this.resolver = resolver;
            sourcePort = 40_000 + random.nextInt(20_000);
            transactionId = random.nextInt(0xFFFF);
            byte[] query = {
                    (byte) (transactionId >> 8), (byte) transactionId, 0x01, 0x00, 0x00, 0x01, 0, 0, 0, 0, 0, 0,
                    7, 'e', 'x', 'a', 'm', 'p', 'l', 'e', 3, 'c', 'o', 'm', 0, 0x00, 0x01, 0x00, 0x01
            };
            packet = new byte[28 + query.length];
            packet[0] = 0x45;
            packet[2] = (byte) (packet.length >> 8);
            packet[3] = (byte) packet.length;
            packet[8] = 64;
            packet[9] = 17;
            System.arraycopy(source, 0, packet, 12, 4);
            System.arraycopy(resolver, 0, packet, 16, 4);
            int sum = checksum(packet, 20);
            packet[10] = (byte) (sum >> 8);
            packet[11] = (byte) sum;
            packet[20] = (byte) (sourcePort >> 8);
            packet[21] = (byte) sourcePort;
            packet[23] = 53;
            int udpLength = 8 + query.length;
            packet[24] = (byte) (udpLength >> 8);
            packet[25] = (byte) udpLength;
            System.arraycopy(query, 0, packet, 28, query.length);
        }

        boolean matches(byte[] p, int off, int len) {
            if (len < 30 || ((p[off] & 0xF0) >>> 4) != 4 || p[off + 9] != 17) return false;
            int ihl = (p[off] & 0x0F) * 4;
            if (len < ihl + 10) return false;
            for (int i = 0; i < 4; i++) if (p[off + 12 + i] != resolver[i]) return false;
            int destinationPort = ((p[off + ihl + 2] & 0xFF) << 8) | (p[off + ihl + 3] & 0xFF);
            int id = ((p[off + ihl + 8] & 0xFF) << 8) | (p[off + ihl + 9] & 0xFF);
            return destinationPort == sourcePort && id == transactionId;
        }

        private static int checksum(byte[] data, int length) {
            long sum = 0;
            for (int i = 0; i < length; i += 2) sum += ((data[i] & 0xFF) << 8) | (data[i + 1] & 0xFF);
            while ((sum >> 16) != 0) sum = (sum & 0xFFFF) + (sum >> 16);
            return (int) (~sum & 0xFFFF);
        }
    }

    @Override
    public void close() {
        if (closed) return;
        closed = true;
        if (session != null) session.close();
        Thread thread = reader;
        if (thread != null) {
            try {
                thread.join(1_000);
            } catch (InterruptedException error) {
                Thread.currentThread().interrupt();
            }
        }
        tunFd = null;
        if (tun != null) {
            try {
                tun.close();
            } catch (IOException ignored) {
                // already closed
            }
        }
    }

    private void status(String message) {
        onStatus.invoke(message);
    }
}
