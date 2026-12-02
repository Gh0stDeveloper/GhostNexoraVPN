package com.ghostnexora.vpn.tunnel;

import com.ghostnexora.vpn.util.AppText;
import com.ghostnexora.vpn.R;

import com.jcraft.jsch.ChannelDirectTCPIP;
import com.jcraft.jsch.Session;

import java.io.Closeable;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.DatagramPacket;
import java.net.DatagramSocket;
import java.net.Inet4Address;
import java.net.Inet6Address;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.net.SocketAddress;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;

import kotlin.Unit;
import kotlin.jvm.functions.Function1;

/**
 * Client for the BadVPN UDP Gateway (badvpn-udpgw) running on the SSH server.
 *
 * <p>All UDP flows of one SSH session share a single direct-tcpip channel to
 * the gateway. Each flow (SOCKS association + destination) gets a connection
 * id. Frames are a 2-byte little-endian length followed by
 * {@code flags(u8) conid(u16 LE) address(ip + port BE) data}.</p>
 */
final class UdpGatewayClient implements Closeable {
    private static final int FLAG_KEEPALIVE = 0x01;
    private static final int FLAG_REBIND = 0x02;
    private static final int FLAG_IPV6 = 0x08;
    private static final int MAX_FLOWS = 1024;
    private static final int MAX_FRAME = 65535;
    private static final long KEEPALIVE_SECONDS = 10;

    private final Session session;
    private final String gatewayHost;
    private final int gatewayPort;
    private final Function1<? super String, Unit> onStatus;
    private final ExecutorService readers = Executors.newCachedThreadPool();
    private final ScheduledExecutorService keepalive = Executors.newSingleThreadScheduledExecutor();
    private final AtomicBoolean closed = new AtomicBoolean(false);
    private final AtomicBoolean firstUplinkReported = new AtomicBoolean(false);
    private final AtomicBoolean firstDownlinkReported = new AtomicBoolean(false);
    private final Object lock = new Object();
    private final LinkedHashMap<String, Flow> flowsByKey = new LinkedHashMap<>(64, 0.75f, true);
    private final Map<Integer, Flow> flowsById = new java.util.HashMap<>();
    private int nextConnectionId = 1;
    private ChannelDirectTCPIP channel;
    private OutputStream channelOutput;

    UdpGatewayClient(Session session, String host, int port, Function1<? super String, Unit> onStatus) {
        this.session = session;
        this.gatewayHost = host;
        this.gatewayPort = port;
        this.onStatus = onStatus;
        keepalive.scheduleWithFixedDelay(this::sendKeepalive, KEEPALIVE_SECONDS, KEEPALIVE_SECONDS, TimeUnit.SECONDS);
    }

    /** Parses {@code host:port} or a bare port (the gateway then listens on the server loopback). */
    static InetSocketAddress parseAddress(String raw) {
        if (raw == null) return null;
        String value = raw.trim();
        if (value.isEmpty()) return null;
        String host = "127.0.0.1";
        String port = value;
        int colon = value.lastIndexOf(':');
        if (colon >= 0) {
            host = value.substring(0, colon).trim();
            if (host.startsWith("[") && host.endsWith("]")) host = host.substring(1, host.length() - 1);
            port = value.substring(colon + 1).trim();
        }
        if (host.isEmpty()) host = "127.0.0.1";
        int parsed;
        try {
            parsed = Integer.parseInt(port);
        } catch (NumberFormatException error) {
            throw new IllegalArgumentException(AppText.get(R.string.ugw_01, value));
        }
        if (parsed < 1 || parsed > 65535) throw new IllegalArgumentException(AppText.get(R.string.ugw_02, value));
        return InetSocketAddress.createUnresolved(host, parsed);
    }

    /** One SOCKS5 UDP ASSOCIATE: a local datagram socket bound to the loopback. */
    final class Association implements Closeable {
        private final DatagramSocket socket;
        private volatile SocketAddress clientEndpoint;

        Association(InetAddress loopback) throws IOException {
            socket = new DatagramSocket(new InetSocketAddress(loopback, 0));
        }

        int getLocalPort() { return socket.getLocalPort(); }

        void run() {
            byte[] buffer = new byte[MAX_FRAME];
            while (!socket.isClosed() && !closed.get()) {
                DatagramPacket packet = new DatagramPacket(buffer, buffer.length);
                try {
                    socket.receive(packet);
                } catch (IOException error) {
                    break;
                }
                clientEndpoint = packet.getSocketAddress();
                try {
                    handleClientDatagram(this, packet.getData(), packet.getOffset(), packet.getLength());
                } catch (IOException error) {
                    status("[UDPGW] " + AppText.get(R.string.ugw_03, safe(error)));
                }
            }
        }

        void deliver(InetAddress source, int port, byte[] data, int offset, int length) {
            SocketAddress endpoint = clientEndpoint;
            if (endpoint == null || socket.isClosed()) return;
            byte[] address = source.getAddress();
            byte[] datagram = new byte[4 + address.length + 2 + length];
            datagram[3] = (byte) (address.length == 4 ? 0x01 : 0x04);
            System.arraycopy(address, 0, datagram, 4, address.length);
            datagram[4 + address.length] = (byte) (port >> 8);
            datagram[5 + address.length] = (byte) port;
            System.arraycopy(data, offset, datagram, 6 + address.length, length);
            try {
                socket.send(new DatagramPacket(datagram, datagram.length, endpoint));
            } catch (IOException ignored) {
                // The local client went away; the association closes with its TCP control socket.
            }
        }

        @Override
        public void close() {
            socket.close();
            synchronized (lock) {
                Iterator<Flow> iterator = flowsByKey.values().iterator();
                while (iterator.hasNext()) {
                    Flow flow = iterator.next();
                    if (flow.association == this) {
                        iterator.remove();
                        flowsById.remove(flow.connectionId);
                    }
                }
            }
        }
    }

    private static final class Flow {
        final Association association;
        final int connectionId;
        boolean announced;

        Flow(Association association, int connectionId) {
            this.association = association;
            this.connectionId = connectionId;
        }
    }

    Association openAssociation(InetAddress loopback) throws IOException {
        if (closed.get()) throw new IOException(AppText.get(R.string.ugw_04));
        Association association = new Association(loopback);
        readers.execute(association::run);
        return association;
    }

    private void handleClientDatagram(Association association, byte[] data, int offset, int length) throws IOException {
        // SOCKS5 UDP request: RSV(2) FRAG(1) ATYP(1) DST.ADDR DST.PORT DATA
        if (length < 10 || data[offset + 2] != 0) return; // fragmented datagrams are not supported
        int cursor = offset + 4;
        InetAddress destination;
        switch (data[offset + 3] & 0xFF) {
            case 0x01: {
                byte[] address = new byte[4];
                System.arraycopy(data, cursor, address, 0, 4);
                destination = InetAddress.getByAddress(address);
                cursor += 4;
                break;
            }
            case 0x04: {
                if (length < 22) return;
                byte[] address = new byte[16];
                System.arraycopy(data, cursor, address, 0, 16);
                destination = InetAddress.getByAddress(address);
                cursor += 16;
                break;
            }
            case 0x03: {
                int nameLength = data[cursor] & 0xFF;
                cursor += 1;
                if (cursor + nameLength + 2 > offset + length) return;
                String name = new String(data, cursor, nameLength, java.nio.charset.StandardCharsets.US_ASCII);
                destination = InetAddress.getByName(name);
                cursor += nameLength;
                break;
            }
            default:
                return;
        }
        if (cursor + 2 > offset + length) return;
        int port = ((data[cursor] & 0xFF) << 8) | (data[cursor + 1] & 0xFF);
        cursor += 2;
        send(association, destination, port, data, cursor, offset + length - cursor);
    }

    private void send(Association association, InetAddress destination, int port,
                      byte[] data, int offset, int length) throws IOException {
        byte[] address = destination.getAddress();
        boolean ipv6 = destination instanceof Inet6Address;
        int payloadLength = 3 + address.length + 2 + length;
        if (payloadLength > MAX_FRAME) return;
        synchronized (lock) {
            String key = System.identityHashCode(association) + "|" + destination.getHostAddress() + "|" + port;
            Flow flow = flowsByKey.get(key);
            if (flow == null) {
                flow = new Flow(association, allocateConnectionId());
                flowsByKey.put(key, flow);
                flowsById.put(flow.connectionId, flow);
            }
            int flags = (ipv6 ? FLAG_IPV6 : 0) | (flow.announced ? 0 : FLAG_REBIND);
            byte[] frame = new byte[2 + payloadLength];
            frame[0] = (byte) payloadLength;
            frame[1] = (byte) (payloadLength >> 8);
            frame[2] = (byte) flags;
            frame[3] = (byte) flow.connectionId;
            frame[4] = (byte) (flow.connectionId >> 8);
            System.arraycopy(address, 0, frame, 5, address.length);
            frame[5 + address.length] = (byte) (port >> 8);
            frame[6 + address.length] = (byte) port;
            System.arraycopy(data, offset, frame, 7 + address.length, length);
            write(frame);
            flow.announced = true;
        }
        if (firstUplinkReported.compareAndSet(false, true)) {
            status("[UDPGW] " + AppText.get(R.string.ugw_05, gatewayHost, gatewayPort));
        }
    }

    /** Caller holds {@link #lock}. Evicts the least recently used flow when the table is full. */
    private int allocateConnectionId() {
        if (flowsByKey.size() >= MAX_FLOWS) {
            Iterator<Flow> eldest = flowsByKey.values().iterator();
            Flow evicted = eldest.next();
            eldest.remove();
            flowsById.remove(evicted.connectionId);
        }
        while (true) {
            int candidate = nextConnectionId;
            nextConnectionId = nextConnectionId >= 0xFFFF ? 1 : nextConnectionId + 1;
            if (!flowsById.containsKey(candidate)) return candidate;
        }
    }

    /** Caller holds {@link #lock}. Opens the gateway channel on first use or after a failure. */
    private void write(byte[] frame) throws IOException {
        if (closed.get()) throw new IOException(AppText.get(R.string.ugw_04));
        try {
            ensureChannel().write(frame);
            channelOutput.flush();
        } catch (IOException error) {
            resetChannel();
            throw error;
        }
    }

    private OutputStream ensureChannel() throws IOException {
        if (channel != null && channel.isConnected() && channelOutput != null) return channelOutput;
        resetChannel();
        try {
            ChannelDirectTCPIP opened = (ChannelDirectTCPIP) session.openChannel("direct-tcpip");
            opened.setHost(gatewayHost);
            opened.setPort(gatewayPort);
            opened.setOrgIPAddress("127.0.0.1");
            opened.setOrgPort(0);
            InputStream input = opened.getInputStream();
            OutputStream output = opened.getOutputStream();
            opened.connect(15_000);
            if (!opened.isConnected()) throw new IOException(AppText.get(R.string.ugw_07));
            channel = opened;
            channelOutput = output;
            // A new gateway connection has no flows: announce every flow again.
            for (Flow flow : flowsByKey.values()) flow.announced = false;
            readers.execute(() -> readLoop(opened, input));
            status("[UDPGW] " + AppText.get(R.string.ugw_08, gatewayHost, gatewayPort));
            return output;
        } catch (IOException error) {
            throw error;
        } catch (Exception error) {
            throw new IOException(AppText.get(R.string.ugw_09, safe(error)), error);
        }
    }

    private void resetChannel() {
        ChannelDirectTCPIP current = channel;
        channel = null;
        channelOutput = null;
        if (current != null) {
            try { current.disconnect(); } catch (Throwable ignored) { }
        }
    }

    private void readLoop(ChannelDirectTCPIP owner, InputStream input) {
        byte[] lengthBytes = new byte[2];
        byte[] frame = new byte[MAX_FRAME];
        try {
            while (!closed.get()) {
                readFully(input, lengthBytes, 2);
                int length = (lengthBytes[0] & 0xFF) | ((lengthBytes[1] & 0xFF) << 8);
                readFully(input, frame, length);
                if (length < 3) continue;
                int flags = frame[0] & 0xFF;
                if ((flags & FLAG_KEEPALIVE) != 0) continue;
                int connectionId = (frame[1] & 0xFF) | ((frame[2] & 0xFF) << 8);
                int addressLength = (flags & FLAG_IPV6) != 0 ? 16 : 4;
                if (length < 3 + addressLength + 2) continue;
                byte[] address = new byte[addressLength];
                System.arraycopy(frame, 3, address, 0, addressLength);
                int port = ((frame[3 + addressLength] & 0xFF) << 8) | (frame[4 + addressLength] & 0xFF);
                int dataOffset = 5 + addressLength;
                Flow flow;
                synchronized (lock) {
                    flow = flowsById.get(connectionId);
                }
                if (flow == null) continue;
                InetAddress source = addressLength == 4
                        ? Inet4Address.getByAddress(address)
                        : Inet6Address.getByAddress(null, address, -1);
                flow.association.deliver(source, port, frame, dataOffset, length - dataOffset);
                if (firstDownlinkReported.compareAndSet(false, true)) {
                    status("[UDPGW] " + AppText.get(R.string.ugw_10));
                }
            }
        } catch (IOException error) {
            if (!closed.get()) status("[UDPGW] " + AppText.get(R.string.ugw_11, safe(error)));
        } finally {
            synchronized (lock) {
                if (channel == owner) resetChannel();
            }
        }
    }

    private void sendKeepalive() {
        synchronized (lock) {
            if (closed.get() || channel == null || !channel.isConnected()) return;
            try {
                write(new byte[]{0x03, 0x00, (byte) FLAG_KEEPALIVE, 0x00, 0x00});
            } catch (IOException ignored) {
                // The next datagram reopens the channel.
            }
        }
    }

    private static void readFully(InputStream input, byte[] buffer, int length) throws IOException {
        int offset = 0;
        while (offset < length) {
            int count = input.read(buffer, offset, length - offset);
            if (count < 0) throw new IOException(AppText.get(R.string.ugw_12));
            offset += count;
        }
    }

    private void status(String message) { onStatus.invoke(message); }

    private static String safe(Throwable error) {
        String message = error.getMessage();
        if (message == null || message.trim().isEmpty()) return error.getClass().getSimpleName();
        String clean = message.replace('\n', ' ').trim();
        return clean.length() <= 160 ? clean : clean.substring(0, 160);
    }

    @Override
    public void close() {
        if (!closed.compareAndSet(false, true)) return;
        keepalive.shutdownNow();
        synchronized (lock) {
            resetChannel();
            flowsByKey.clear();
            flowsById.clear();
        }
        readers.shutdownNow();
    }
}
