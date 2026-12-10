package com.ghostnexora.vpn.tunnel.openvpn;

import java.io.Closeable;
import java.io.DataInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.DatagramPacket;
import java.net.DatagramSocket;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.net.Socket;
import java.nio.charset.StandardCharsets;
import java.security.GeneralSecurityException;
import java.security.SecureRandom;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.Iterator;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import java.util.concurrent.BlockingQueue;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicLong;

import javax.net.ssl.SSLContext;
import javax.net.ssl.SSLException;

/**
 * OpenVPN client session: transport, reliable TLS control channel, key
 * exchange, PUSH_REPLY, AEAD data channel, keepalive and renegotiation.
 *
 * <p>This class has no Android dependency. Sockets are created by a
 * {@link SocketFactory} so that the Android runtime can keep them outside the
 * VPN, and decrypted IP packets are delivered to a {@link Listener}.</p>
 */
public final class OvpnSession implements Closeable {
    public interface SocketFactory {
        DatagramSocket udp(InetSocketAddress remote) throws IOException;

        Socket tcp(String host, int port, int timeoutMs) throws IOException;

        InetAddress[] resolve(String host) throws IOException;
    }

    public interface Listener {
        void onStatus(String message);

        void onPacket(byte[] packet, int offset, int length);
    }

    static final int P_CONTROL_SOFT_RESET_V1 = 3;
    static final int P_CONTROL_V1 = 4;
    static final int P_ACK_V1 = 5;
    static final int P_DATA_V1 = 6;
    static final int P_CONTROL_HARD_RESET_CLIENT_V2 = 7;
    static final int P_CONTROL_HARD_RESET_SERVER_V2 = 8;
    static final int P_DATA_V2 = 9;
    static final int P_CONTROL_HARD_RESET_CLIENT_V3 = 10;

    static final byte[] PING = {
            0x2a, 0x18, 0x7b, (byte) 0xf3, 0x64, 0x1e, (byte) 0xb4, (byte) 0xcb,
            0x07, (byte) 0xed, 0x2d, 0x0a, (byte) 0x98, 0x1f, (byte) 0xc7, 0x48
    };
    static final byte[] OCC = {
            0x28, 0x7f, 0x34, 0x6b, (byte) 0xd4, (byte) 0xef, 0x7a, (byte) 0x81,
            0x2d, 0x56, (byte) 0xb8, (byte) 0xd3, (byte) 0xaf, (byte) 0xc5, 0x45, (byte) 0x9c
    };
    private static final int OCC_EXIT = 6;
    private static final int CONTROL_CHUNK = 1100;
    private static final int SEND_WINDOW = 6;
    private static final int MAX_ACKS = 8;
    private static final long TRANSITION_WINDOW_MS = 60_000L;

    private final OvpnConfig config;
    private final String username;
    private final String password;
    private final SocketFactory sockets;
    private final Listener listener;
    private final SecureRandom random = new SecureRandom();
    private final byte[] sessionId = new byte[8];
    private final Map<Integer, KeyState> keys = new ConcurrentHashMap<>();
    private final AtomicLong bytesIn = new AtomicLong();
    private final AtomicLong bytesOut = new AtomicLong();
    private final AtomicLong decompressedPackets = new AtomicLong();

    private SSLContext sslContext;
    private OvpnControlWrapper wrapper;
    private Transport transport;
    private Thread loopThread;
    private volatile boolean closed;
    private volatile boolean alive;
    private volatile String failure;
    private CountDownLatch ready;
    private OvpnPushReply pushReply;
    private OvpnPushReply.Collector pushCollector;
    private String authToken;
    private String cipherName;
    private OvpnConfig.Compression compression;
    private int peerId = -1;
    private byte[] peerSessionId;
    private volatile KeyState primary;
    private int nextKeyId = 1;
    private long lastReceived;
    private volatile long lastSent;
    private long nextPushRequest;
    private long primaryEstablishedAt;
    private int pingSeconds;
    private int pingRestartSeconds;
    private boolean compressedWarning;
    private int authFailures;
    private OvpnConfig.Proxy proxyOverride;
    private OvpnProxy.PayloadSource payloadSource;
    /** App-level SNI (profile field); wins over the SNI of the .ovpn file. */
    private String sniOverride;
    /**
     * Local override of the .ovpn remotes (127.0.0.1 through a chain such as
     * SSH or DNS): the session connects here instead of to the file remotes,
     * and no proxy is used for it — the transport is already the chain.
     */
    private OvpnConfig.Remote remoteOverride;
    /** Remote of the current connect attempt, for the TLS SNI port. */
    private OvpnConfig.Remote currentRemote;

    public OvpnSession(OvpnConfig config, String username, String password, SocketFactory sockets, Listener listener) {
        this.config = config;
        this.username = config.authUserPass ? nonEmpty(username, config.inlineUsername) : null;
        this.password = config.authUserPass ? nonEmpty(password, config.inlinePassword) : null;
        this.sockets = sockets;
        this.listener = listener;
    }

    private static String nonEmpty(String primary, String fallback) {
        return primary != null && !primary.isEmpty() ? primary : (fallback != null ? fallback : "");
    }

    // ── Public API ──────────────────────────────────────────────────────

    /**
     * Optional proxy that replaces the one in the profile, and optional custom
     * payload sent before OpenVPN. Both require a TCP remote.
     */
    public void setTransportOptions(OvpnConfig.Proxy proxy, OvpnProxy.PayloadSource payload) {
        this.proxyOverride = proxy;
        this.payloadSource = payload;
    }

    /** SNI host from the app profile; blank means "use the .ovpn file". */
    public void setSniOverride(String sniHost) {
        this.sniOverride = sniHost;
    }

    /** Replaces every remote of the .ovpn file with one local endpoint. */
    public void setRemoteOverride(String host, int port, boolean tcp) {
        this.remoteOverride = new OvpnConfig.Remote(host, port, tcp);
    }

    private String effectiveSniHost() {
        if (sniOverride != null && !sniOverride.trim().isEmpty()) return sniOverride.trim();
        return config.effectiveSniHost();
    }

    /** Connects to the first reachable remote and waits for the pushed configuration. */
    public OvpnPushReply connect(long timeoutMs) throws OvpnException {
        if (config.authUserPass && (username == null || username.isEmpty())) {
            throw new OvpnException(OvpnText.get("ov_session_01"));
        }
        sslContext = OvpnCredentials.context(config);
        if (config.offeredCiphers().isEmpty()) {
            throw new OvpnException(OvpnText.get("ov_session_02"));
        }
        List<OvpnConfig.Remote> remotes = remoteOverride != null
                ? java.util.Collections.singletonList(remoteOverride)
                : new ArrayList<>(config.remotes);
        if (config.remoteRandom) Collections.shuffle(remotes, random);
        long deadline = System.currentTimeMillis() + timeoutMs;
        OvpnException last = null;
        for (OvpnConfig.Remote remote : remotes) {
            long remaining = deadline - System.currentTimeMillis();
            if (remaining <= 1000) break;
            try {
                return connectTo(remote, Math.min(remaining, 30_000L));
            } catch (OvpnException error) {
                last = error;
                status("[OPENVPN] " + remote + " · " + error.getMessage());
                stopLoop();
            }
        }
        throw last != null ? last : new OvpnException(OvpnText.get("ov_session_03"));
    }

    public boolean isAlive() {
        return alive && !closed;
    }

    public String failure() {
        return failure;
    }

    public OvpnPushReply pushReply() {
        return pushReply;
    }

    public long bytesIn() { return bytesIn.get(); }

    public long bytesOut() { return bytesOut.get(); }

    /** Packets the server sent compressed (LZO or LZ4) that were decompressed. */
    public long decompressedPackets() { return decompressedPackets.get(); }

    /** Encrypts and sends one IP packet. Packets are dropped while no data key is ready. */
    public void sendPacket(byte[] packet, int offset, int length) {
        KeyState key = primary;
        Transport current = transport;
        if (key == null || key.data == null || current == null || closed) return;
        try {
            byte[] framed = frame(packet, offset, length);
            byte[] wire = key.data.encrypt(dataHead(key.id), framed, 0, framed.length);
            current.send(wire);
            lastSent = System.currentTimeMillis();
            bytesOut.addAndGet(length);
        } catch (GeneralSecurityException | IOException error) {
            // A transport error is reported by the network loop.
        }
    }

    @Override
    public void close() {
        if (closed) return;
        KeyState key = primary;
        Transport current = transport;
        if (key != null && key.data != null && current != null && current.isDatagram()) {
            // Explicit exit notification so the server frees the client slot immediately.
            byte[] exit = Arrays.copyOf(OCC, OCC.length + 1);
            exit[OCC.length] = OCC_EXIT;
            try {
                byte[] framed = frame(exit, 0, exit.length);
                byte[] wire = key.data.encrypt(dataHead(key.id), framed, 0, framed.length);
                current.send(wire);
                current.send(wire);
            } catch (Exception ignored) {
                // best effort
            }
        }
        closed = true;
        alive = false;
        stopLoop();
    }

    // ── Connection ──────────────────────────────────────────────────────

    private OvpnPushReply connectTo(OvpnConfig.Remote remote, long timeoutMs) throws OvpnException {
        resetState();
        currentRemote = remote;
        status("[OPENVPN] " + OvpnText.get("ovpn_connecting", remote.host + ":" + remote.port, remote.tcp ? "TCP" : "UDP", config.transportSummary().split(" · ")[1]));
        OvpnConfig.Proxy proxy = remoteOverride != null
                ? null // the local chain is the transport; a proxy would break it
                : proxyOverride != null ? proxyOverride : config.proxy;
        if ((proxy != null || payloadSource != null) && !remote.tcp) {
            throw new OvpnException(OvpnText.get("ov_session_04"));
        }
        try {
            transport = remote.tcp
                    ? TcpTransport.open(OvpnProxy.open(sockets, remote, proxy, payloadSource,
                            (int) Math.min(timeoutMs, 15_000L), this::status))
                    : UdpTransport.open(sockets, remote);
        } catch (IOException error) {
            throw new OvpnException(OvpnText.get("ov_session_05", error.getMessage()), error);
        }
        wrapper = OvpnControlWrapper.create(config);
        ready = new CountDownLatch(1);
        KeyState initial = new KeyState(0);
        keys.put(0, initial);
        try {
            initial.sendReset();
        } catch (IOException error) {
            throw new OvpnException(OvpnText.get("ov_session_06", error.getMessage()), error);
        }
        lastReceived = System.currentTimeMillis();
        loopThread = new Thread(this::loop, "openvpn-session");
        loopThread.setDaemon(true);
        loopThread.start();
        try {
            if (!ready.await(timeoutMs, TimeUnit.MILLISECONDS)) {
                throw new OvpnException(peerSessionId == null
                        ? OvpnText.get("ov_session_07")
                        : OvpnText.get("ov_session_08"));
            }
        } catch (InterruptedException error) {
            Thread.currentThread().interrupt();
            throw new OvpnException(OvpnText.get("ov_session_09"));
        }
        if (failure != null) throw new OvpnException(failure);
        return pushReply;
    }

    private void resetState() {
        keys.clear();
        random.nextBytes(sessionId);
        peerSessionId = null;
        primary = null;
        pushReply = null;
        pushCollector = new OvpnPushReply.Collector();
        authToken = null;
        cipherName = null;
        compression = config.compression;
        peerId = -1;
        failure = null;
        alive = false;
        nextKeyId = 1;
        pingSeconds = config.pingSeconds;
        pingRestartSeconds = config.pingRestartSeconds;
    }

    private void stopLoop() {
        Transport current = transport;
        if (current != null) current.close();
        Thread thread = loopThread;
        if (thread != null && thread != Thread.currentThread()) {
            thread.interrupt();
            try {
                thread.join(2000);
            } catch (InterruptedException ignored) {
                Thread.currentThread().interrupt();
            }
        }
        for (KeyState key : keys.values()) key.dispose();
    }

    private void fail(String message) {
        if (failure == null) failure = message;
        alive = false;
        status("[OPENVPN] ERROR · " + message);
        CountDownLatch latch = ready;
        if (latch != null) latch.countDown();
    }

    private void loop() {
        Transport current = transport;
        try {
            while (!closed && !Thread.currentThread().isInterrupted() && failure == null) {
                byte[] packet = current.poll(200);
                if (packet != null) {
                    handlePacket(packet);
                }
                timers();
                for (KeyState key : keys.values()) key.flush();
            }
        } catch (InterruptedException ignored) {
            Thread.currentThread().interrupt();
        } catch (IOException error) {
            if (!closed) fail(OvpnText.get("ov_session_10", safe(error)));
        } catch (OvpnException error) {
            fail(error.getMessage());
        } catch (RuntimeException error) {
            if (!closed) fail(OvpnText.get("ov_session_11", safe(error)));
        }
        alive = false;
    }

    // ── Incoming packets ────────────────────────────────────────────────

    private void handlePacket(byte[] packet) throws IOException, OvpnException {
        if (packet.length < 1) return;
        int opcode = (packet[0] & 0xFF) >>> 3;
        int keyId = packet[0] & 0x07;
        if (opcode == P_DATA_V1 || opcode == P_DATA_V2) {
            handleData(packet, opcode, keyId);
            return;
        }
        if (packet.length < OvpnControlWrapper.HEADER + 1) return;
        byte[] sid = Arrays.copyOfRange(packet, 1, 9);
        if (peerSessionId != null && !Arrays.equals(sid, peerSessionId)) return;
        byte[] body = wrapper.unwrap(packet, packet.length);
        if (body == null) return;

        int cursor = 0;
        int ackCount = body[cursor++] & 0xFF;
        if (body.length < 1 + ackCount * 4 + (ackCount > 0 ? 8 : 0)) return;
        long[] acks = new long[ackCount];
        for (int i = 0; i < ackCount; i++) {
            acks[i] = OvpnControlWrapper.getInt(body, cursor);
            cursor += 4;
        }
        if (ackCount > 0) {
            byte[] remote = Arrays.copyOfRange(body, cursor, cursor + 8);
            cursor += 8;
            if (!Arrays.equals(remote, sessionId)) return;
        }
        long messageId = -1;
        byte[] payload = new byte[0];
        if (opcode != P_ACK_V1) {
            if (body.length < cursor + 4) return;
            messageId = OvpnControlWrapper.getInt(body, cursor);
            cursor += 4;
            payload = Arrays.copyOfRange(body, cursor, body.length);
        }

        if (opcode == P_CONTROL_HARD_RESET_SERVER_V2) {
            if (peerSessionId == null) {
                peerSessionId = sid;
                status("[OPENVPN] " + OvpnText.get("ov_session_12"));
            }
        } else if (peerSessionId == null) {
            return;
        }
        lastReceived = System.currentTimeMillis();

        KeyState key = keys.get(keyId);
        if (opcode == P_CONTROL_SOFT_RESET_V1 && (key == null || key.retired)) {
            key = new KeyState(keyId);
            keys.put(keyId, key);
            nextKeyId = keyId % 7 + 1;
            status("[OPENVPN] " + OvpnText.get("ov_session_13"));
            key.sendReset();
        }
        if (key == null) return;
        key.acknowledge(acks);
        if (messageId >= 0) key.receive(messageId, opcode, payload);
    }

    private void handleData(byte[] packet, int opcode, int keyId) throws IOException {
        KeyState key = keys.get(keyId);
        if (key == null || key.data == null) return;
        int headLength = opcode == P_DATA_V2 ? 4 : 1;
        byte[] plaintext = key.data.decrypt(packet, packet.length, headLength);
        if (plaintext == null) return;
        lastReceived = System.currentTimeMillis();
        byte[] ip = unframe(plaintext);
        if (ip == null || ip.length == 0) return;
        if (ip.length == PING.length && Arrays.equals(ip, PING)) return;
        if (ip.length > OCC.length && startsWith(ip, OCC)) {
            if ((ip[OCC.length] & 0xFF) == OCC_EXIT) fail(OvpnText.get("ov_session_14"));
            return;
        }
        bytesIn.addAndGet(ip.length);
        listener.onPacket(ip, 0, ip.length);
    }

    private static boolean startsWith(byte[] data, byte[] prefix) {
        for (int i = 0; i < prefix.length; i++) if (data[i] != prefix[i]) return false;
        return true;
    }

    // ── Timers ──────────────────────────────────────────────────────────

    private void timers() throws IOException, OvpnException {
        long now = System.currentTimeMillis();
        for (KeyState key : keys.values()) key.retransmit(now);

        if (pushReply == null && primary != null && now >= nextPushRequest) {
            sendPushRequest(primary);
        }
        if (alive) {
            if (pingSeconds > 0 && now - lastSent >= pingSeconds * 1000L) {
                sendPacketRaw(PING);
            }
            if (pingRestartSeconds > 0 && now - lastReceived > pingRestartSeconds * 1000L) {
                fail(OvpnText.get("ov_session_15", pingRestartSeconds));
                return;
            }
            if (config.renegSeconds > 0 && primaryEstablishedAt > 0
                    && now - primaryEstablishedAt > (config.renegSeconds + 30L) * 1000L
                    && !renegotiating()) {
                startRenegotiation();
            }
        }
        // Drop keys that left the transition window.
        for (Iterator<KeyState> iterator = keys.values().iterator(); iterator.hasNext(); ) {
            KeyState key = iterator.next();
            if (key.retired && now - key.retiredAt > TRANSITION_WINDOW_MS) {
                key.dispose();
                iterator.remove();
            }
        }
    }

    private boolean renegotiating() {
        for (KeyState key : keys.values()) if (!key.retired && key != primary) return true;
        return false;
    }

    private void startRenegotiation() throws IOException, OvpnException {
        int id = nextKeyId;
        nextKeyId = id % 7 + 1;
        KeyState key = new KeyState(id);
        keys.put(id, key);
        status("[OPENVPN] " + OvpnText.get("ov_session_16"));
        key.sendReset();
    }

    private void sendPacketRaw(byte[] data) {
        sendPacket(data, 0, data.length);
        bytesOut.addAndGet(-data.length);
    }

    // ── Control messages over TLS ───────────────────────────────────────

    private void sendPushRequest(KeyState key) throws SSLException {
        key.tls.write("PUSH_REQUEST\0".getBytes(StandardCharsets.US_ASCII));
        nextPushRequest = System.currentTimeMillis() + 3000L;
    }

    private void handleControlMessage(KeyState key, String message) throws OvpnException, IOException {
        if (message.startsWith("PUSH_REPLY")) {
            if (pushReply != null) return;
            OvpnPushReply reply = pushCollector.add(message);
            if (reply == null) return;
            applyPushReply(key, reply);
        } else if (message.startsWith("AUTH_FAILED")) {
            String reason = message.length() > "AUTH_FAILED".length() + 1
                    ? message.substring("AUTH_FAILED".length() + 1) : "";
            authFailures++;
            fail(OvpnText.get("ov_session_17", (reason.isEmpty() ? "" : ": " + reason)));
        } else if (message.startsWith("AUTH_PENDING")) {
            status("[OPENVPN] " + OvpnText.get("ov_session_18"));
            nextPushRequest = System.currentTimeMillis() + 5000L;
        } else if (message.startsWith("RESTART") || message.startsWith("HALT")) {
            fail(OvpnText.get("ov_session_19", message.split(",")[0]));
        } else if (message.startsWith("INFO")) {
            status("[OPENVPN] " + OvpnText.get("ovpn_server_info", message));
        }
    }

    private void applyPushReply(KeyState key, OvpnPushReply reply) throws OvpnException {
        String negotiated = reply.cipher != null ? reply.cipher : config.cipher;
        if (negotiated == null || !OvpnDataCipher.isSupported(negotiated)) {
            throw new OvpnException(OvpnText.get("ov_session_20", (negotiated != null ? negotiated : "BF-CBC")));
        }
        if (reply.localAddress == null) throw new OvpnException(OvpnText.get("ov_session_21"));
        cipherName = negotiated;
        peerId = reply.peerId;
        if (reply.compression != null) compression = reply.compression;
        if (reply.pingSeconds > 0) pingSeconds = reply.pingSeconds;
        if (reply.pingRestartSeconds > 0) pingRestartSeconds = reply.pingRestartSeconds;
        if (reply.authToken != null) authToken = reply.authToken;
        key.installData(cipherName);
        primary = key;
        primaryEstablishedAt = System.currentTimeMillis();
        pushReply = reply;
        alive = true;
        lastSent = System.currentTimeMillis();
        status("[OPENVPN] " + OvpnText.get("ov_session_22", reply.localAddress, (peerId >= 0 ? " · peer-id " + peerId : "")));
        CountDownLatch latch = ready;
        if (latch != null) latch.countDown();
    }

    private void onKeyExchangeComplete(KeyState key) throws OvpnException, IOException {
        if (pushReply == null) {
            status("[OPENVPN] " + OvpnText.get("ov_session_23"));
            primary = key;
            sendPushRequest(key);
            return;
        }
        key.installData(cipherName);
        KeyState previous = primary;
        primary = key;
        primaryEstablishedAt = System.currentTimeMillis();
        if (previous != null && previous != key) {
            previous.retired = true;
            previous.retiredAt = System.currentTimeMillis();
        }
        status("[OPENVPN] " + OvpnText.get("ov_session_24", key.id));
    }

    // ── Data framing ────────────────────────────────────────────────────

    private byte[] dataHead(int keyId) {
        if (peerId >= 0) {
            return new byte[]{
                    (byte) ((P_DATA_V2 << 3) | keyId),
                    (byte) (peerId >>> 16), (byte) (peerId >>> 8), (byte) peerId
            };
        }
        return new byte[]{(byte) ((P_DATA_V1 << 3) | keyId)};
    }

    private byte[] frame(byte[] data, int offset, int length) {
        OvpnConfig.Compression mode = compression;
        switch (mode) {
            case LZO: {
                byte[] out = new byte[length + 1];
                out[0] = (byte) 0xFA;
                System.arraycopy(data, offset, out, 1, length);
                return out;
            }
            case V1: {
                if (length == 0) return new byte[]{(byte) 0xFB};
                byte[] out = new byte[length + 1];
                out[0] = (byte) 0xFB;
                System.arraycopy(data, offset + 1, out, 1, length - 1);
                out[length] = data[offset];
                return out;
            }
            case V2: {
                if (length > 0 && data[offset] == 0x50) {
                    byte[] out = new byte[length + 2];
                    out[0] = 0x50;
                    out[1] = 0x00;
                    System.arraycopy(data, offset, out, 2, length);
                    return out;
                }
                return Arrays.copyOfRange(data, offset, offset + length);
            }
            default:
                return Arrays.copyOfRange(data, offset, offset + length);
        }
    }

    private byte[] unframe(byte[] data) {
        if (data.length == 0) return data;
        int first = data[0] & 0xFF;
        switch (compression) {
            case LZO:
            case V1:
                if (first == 0xFA) return Arrays.copyOfRange(data, 1, data.length);
                if (first == 0xFB) {
                    byte[] out = new byte[data.length - 1];
                    if (out.length == 0) return out;
                    out[0] = data[data.length - 1];
                    System.arraycopy(data, 1, out, 1, out.length - 1);
                    return out;
                }
                if (first == 0x66) return decompressed(OvpnCompression.lzo(data, 1, data.length - 1));
                if (first == 0x69) return decompressed(OvpnCompression.lz4(data, 1, data.length - 1));
                return null;
            case V2:
                if (first != 0x50) return data;
                if (data.length < 2) return null;
                switch (data[1]) {
                    case 0x00: return Arrays.copyOfRange(data, 2, data.length);
                    case 0x01: return decompressed(OvpnCompression.lz4(data, 2, data.length - 2));
                    case 0x02: return decompressed(OvpnCompression.lzo(data, 2, data.length - 2));
                    default: return null;
                }
            default:
                return data;
        }
    }

    private byte[] decompressed(byte[] data) {
        if (data == null) warnCompressed();
        else decompressedPackets.incrementAndGet();
        return data;
    }

    private void warnCompressed() {
        if (compressedWarning) return;
        compressedWarning = true;
        status("[OPENVPN] " + OvpnText.get("ov_session_25"));
    }

    private void status(String message) {
        try {
            listener.onStatus(message);
        } catch (RuntimeException ignored) {
            // listener errors never stop the session
        }
    }

    private static String safe(Throwable error) {
        String message = error.getMessage();
        return message == null || message.trim().isEmpty() ? error.getClass().getSimpleName() : message;
    }

    // ── Key state: reliable control channel + TLS + data cipher ─────────

    private final class KeyState {
        final int id;
        long sendNext = 0;
        final TreeMap<Long, Outgoing> unacked = new TreeMap<>();
        final List<Outgoing> queued = new ArrayList<>();
        long receiveNext = 0;
        final TreeMap<Long, Incoming> receiveBuffer = new TreeMap<>();
        final List<Long> pendingAcks = new ArrayList<>();
        boolean resetSent;
        boolean peerReset;
        OvpnTls tls;
        OvpnKeyMethod keyMethod;
        boolean keyMethodSent;
        boolean keyMethodDone;
        byte[] keyBlock;
        OvpnDataCipher data;
        byte[] plaintext = new byte[0];
        volatile boolean retired;
        long retiredAt;

        KeyState(int id) {
            this.id = id;
        }

        void sendReset() throws IOException {
            int opcode = id == 0 && primary == null && pushReply == null
                    ? (wrapper.usesTlsCryptV2() ? P_CONTROL_HARD_RESET_CLIENT_V3 : P_CONTROL_HARD_RESET_CLIENT_V2)
                    : P_CONTROL_SOFT_RESET_V1;
            enqueue(opcode, new byte[0]);
            resetSent = true;
            flush();
        }

        void enqueue(int opcode, byte[] payload) {
            queued.add(new Outgoing(sendNext++, opcode, payload));
        }

        void acknowledge(long[] acks) {
            for (long ack : acks) unacked.remove(ack);
        }

        void receive(long messageId, int opcode, byte[] payload) throws IOException, OvpnException {
            if (messageId > receiveNext + 64) return;
            if (!pendingAcks.contains(messageId)) pendingAcks.add(messageId);
            if (messageId < receiveNext || receiveBuffer.containsKey(messageId)) return;
            receiveBuffer.put(messageId, new Incoming(opcode, payload));
            while (receiveBuffer.containsKey(receiveNext)) {
                Incoming next = receiveBuffer.remove(receiveNext);
                receiveNext++;
                process(next.opcode, next.payload);
            }
        }

        private void process(int opcode, byte[] payload) throws IOException, OvpnException {
            if (opcode == P_CONTROL_HARD_RESET_SERVER_V2 || opcode == P_CONTROL_SOFT_RESET_V1) {
                peerReset = true;
                if (resetSent && tls == null) startTls();
                return;
            }
            if (opcode != P_CONTROL_V1 || tls == null) return;
            try {
                tls.feed(payload);
            } catch (SSLException error) {
                throw new OvpnException(OvpnText.get("ov_session_26", safe(error)), error);
            }
            afterTls();
        }

        private void startTls() throws IOException, OvpnException {
            try {
                tls = new OvpnTls(sslContext, effectiveSniHost(),
                        currentRemote != null ? currentRemote.port : 0);
                tls.start();
            } catch (SSLException error) {
                throw new OvpnException(OvpnText.get("ov_session_27", safe(error)), error);
            }
            afterTls();
        }

        private void afterTls() throws IOException, OvpnException {
            if (tls.isHandshakeDone() && !keyMethodSent) {
                if (id == 0) status("[OPENVPN] " + OvpnText.get("ov_session_28", tls.describe()));
                keyMethod = new OvpnKeyMethod(random);
                String user = username;
                String pass = password;
                if (user != null && authToken != null && id != 0) pass = authToken;
                tls.write(keyMethod.clientMessage(optionsString(), user, pass, peerInfo()));
                keyMethodSent = true;
            }
            byte[] incoming = tls.takeIncoming();
            if (incoming.length > 0) {
                plaintext = OvpnKeyMethod.concat(plaintext, incoming);
                consumePlaintext();
            }
        }

        private void consumePlaintext() throws IOException, OvpnException {
            if (!keyMethodDone) {
                int[] consumed = new int[1];
                OvpnKeyMethod.ServerKeys server = OvpnKeyMethod.parseServer(plaintext, plaintext.length, consumed);
                if (server == null) return;
                plaintext = Arrays.copyOfRange(plaintext, consumed[0], plaintext.length);
                try {
                    keyBlock = keyMethod.deriveKeyBlock(server, sessionId, peerSessionId);
                } catch (GeneralSecurityException error) {
                    throw new OvpnException(OvpnText.get("ov_session_29"), error);
                }
                keyMethod.wipe();
                keyMethodDone = true;
                onKeyExchangeComplete(this);
            }
            while (true) {
                int end = -1;
                for (int i = 0; i < plaintext.length; i++) {
                    if (plaintext[i] == 0) {
                        end = i;
                        break;
                    }
                }
                if (end < 0) break;
                String message = new String(plaintext, 0, end, StandardCharsets.UTF_8);
                plaintext = Arrays.copyOfRange(plaintext, end + 1, plaintext.length);
                if (!message.isEmpty()) handleControlMessage(this, message);
            }
        }

        void installData(String cipher) throws OvpnException {
            if (data != null) return;
            data = new OvpnDataCipher(cipher, keyBlock, config.authDigest);
            Arrays.fill(keyBlock, (byte) 0);
        }

        /** Sends queued control packets inside the window, TLS output and pending acks. */
        void flush() throws IOException {
            if (tls != null) {
                byte[] out = tls.takeOutgoing();
                for (int offset = 0; offset < out.length; offset += CONTROL_CHUNK) {
                    enqueue(P_CONTROL_V1, Arrays.copyOfRange(out, offset, Math.min(out.length, offset + CONTROL_CHUNK)));
                }
            }
            long now = System.currentTimeMillis();
            while (!queued.isEmpty() && unacked.size() < SEND_WINDOW) {
                Outgoing next = queued.remove(0);
                unacked.put(next.id, next);
                transmit(next, now);
            }
            if (!pendingAcks.isEmpty() && peerSessionId != null) {
                Transport current = transport;
                if (current == null) return;
                current.send(control(P_ACK_V1, -1, new byte[0]));
            }
        }

        void retransmit(long now) throws IOException {
            for (Outgoing out : unacked.values()) {
                if (now >= out.sentAt + out.timeout) {
                    out.timeout = Math.min(out.timeout * 2, 8000L);
                    transmit(out, now);
                }
            }
        }

        private void transmit(Outgoing out, long now) throws IOException {
            out.sentAt = now;
            Transport current = transport;
            if (current == null) return;
            current.send(control(out.opcode, out.id, out.payload));
        }

        /** Builds a wrapped control packet carrying as many pending acks as fit. */
        private byte[] control(int opcode, long messageId, byte[] payload) throws IOException {
            int ackCount = peerSessionId == null ? 0 : Math.min(MAX_ACKS, pendingAcks.size());
            int length = 1 + ackCount * 4 + (ackCount > 0 ? 8 : 0) + (messageId >= 0 ? 4 : 0) + payload.length;
            byte[] body = new byte[length];
            int cursor = 0;
            body[cursor++] = (byte) ackCount;
            for (int i = 0; i < ackCount; i++) {
                OvpnControlWrapper.putInt(body, cursor, pendingAcks.remove(0));
                cursor += 4;
            }
            if (ackCount > 0) {
                System.arraycopy(peerSessionId, 0, body, cursor, 8);
                cursor += 8;
            }
            if (messageId >= 0) {
                OvpnControlWrapper.putInt(body, cursor, messageId);
                cursor += 4;
            }
            System.arraycopy(payload, 0, body, cursor, payload.length);
            try {
                return wrapper.wrap((byte) ((opcode << 3) | id), sessionId, body);
            } catch (GeneralSecurityException error) {
                throw new IOException(OvpnText.get("ov_session_30"), error);
            }
        }

        void dispose() {
            if (tls != null) tls.close();
            if (data != null) data.destroy();
            if (keyMethod != null) keyMethod.wipe();
        }
    }

    private static final class Outgoing {
        final long id;
        final int opcode;
        final byte[] payload;
        long sentAt;
        long timeout = 1500L;

        Outgoing(long id, int opcode, byte[] payload) {
            this.id = id;
            this.opcode = opcode;
            this.payload = payload;
        }
    }

    private static final class Incoming {
        final int opcode;
        final byte[] payload;

        Incoming(int opcode, byte[] payload) {
            this.opcode = opcode;
            this.payload = payload;
        }
    }

    private String optionsString() {
        boolean tcp = transport != null && !transport.isDatagram();
        return "V4,dev-type tun,link-mtu 1549,tun-mtu 1500,proto " + (tcp ? "TCPv4_CLIENT" : "UDPv4")
                + ",cipher " + config.offeredCiphers().get(0) + ",auth [null-digest],keysize 256,key-method 2,tls-client";
    }

    private String peerInfo() {
        return "IV_VER=2.6.12\n"
                + "IV_PLAT=android\n"
                + "IV_PROTO=6\n"
                + "IV_NCP=2\n"
                + "IV_CIPHERS=" + String.join(":", config.offeredCiphers()) + "\n"
                + "IV_LZO=1\n"
                + "IV_LZ4=1\n"
                + "IV_LZ4v2=1\n"
                + "IV_COMP_STUB=1\n"
                + "IV_COMP_STUBv2=1\n"
                + "IV_TCPNL=1\n"
                + "IV_GUI_VER=NexoraTunnel\n";
    }

    // ── Transports ──────────────────────────────────────────────────────

    private interface Transport {
        void send(byte[] packet) throws IOException;

        byte[] poll(long timeoutMs) throws IOException, InterruptedException;

        boolean isDatagram();

        void close();
    }

    private abstract static class QueuedTransport implements Transport {
        final BlockingQueue<byte[]> incoming = new LinkedBlockingQueue<>(4096);
        volatile IOException error;
        volatile boolean closing;

        @Override
        public byte[] poll(long timeoutMs) throws IOException, InterruptedException {
            byte[] packet = incoming.poll(timeoutMs, TimeUnit.MILLISECONDS);
            if (packet == null && error != null) throw error;
            return packet;
        }

        void startReader(String name, Runnable body) {
            Thread thread = new Thread(() -> {
                try {
                    body.run();
                } catch (RuntimeException failure) {
                    if (!closing) error = new IOException(failure.getMessage(), failure);
                }
            }, name);
            thread.setDaemon(true);
            thread.start();
        }
    }

    private static final class UdpTransport extends QueuedTransport {
        private final DatagramSocket socket;

        private UdpTransport(DatagramSocket socket) {
            this.socket = socket;
        }

        static UdpTransport open(SocketFactory sockets, OvpnConfig.Remote remote) throws IOException {
            InetAddress[] addresses = sockets.resolve(remote.host);
            if (addresses.length == 0) throw new IOException(OvpnText.get("ov_session_31", remote.host));
            InetSocketAddress target = new InetSocketAddress(addresses[0], remote.port);
            UdpTransport transport = new UdpTransport(sockets.udp(target));
            transport.startReader("openvpn-udp", transport::readLoop);
            return transport;
        }

        private void readLoop() {
            byte[] buffer = new byte[65535];
            while (!closing) {
                DatagramPacket packet = new DatagramPacket(buffer, buffer.length);
                try {
                    socket.receive(packet);
                    incoming.offer(Arrays.copyOfRange(packet.getData(), packet.getOffset(),
                            packet.getOffset() + packet.getLength()));
                } catch (java.net.SocketTimeoutException timeout) {
                    // keep waiting
                } catch (java.net.PortUnreachableException unreachable) {
                    // ICMP port unreachable can be transient while the server restarts.
                } catch (IOException failure) {
                    if (!closing) error = failure;
                    return;
                }
            }
        }

        @Override
        public void send(byte[] packet) throws IOException {
            socket.send(new DatagramPacket(packet, packet.length));
        }

        @Override
        public boolean isDatagram() { return true; }

        @Override
        public void close() {
            closing = true;
            socket.close();
        }
    }

    private static final class TcpTransport extends QueuedTransport {
        private final Socket socket;
        private final OutputStream output;

        private TcpTransport(Socket socket) throws IOException {
            this.socket = socket;
            this.output = socket.getOutputStream();
        }

        static TcpTransport open(Socket socket) throws IOException {
            socket.setTcpNoDelay(true);
            socket.setSoTimeout(0);
            TcpTransport transport = new TcpTransport(socket);
            transport.startReader("openvpn-tcp", transport::readLoop);
            return transport;
        }

        private void readLoop() {
            try {
                InputStream raw = socket.getInputStream();
                DataInputStream input = new DataInputStream(raw);
                while (!closing) {
                    int length = input.readUnsignedShort();
                    byte[] packet = new byte[length];
                    input.readFully(packet);
                    incoming.put(packet);
                }
            } catch (IOException failure) {
                if (!closing) error = failure;
            } catch (InterruptedException interrupted) {
                Thread.currentThread().interrupt();
            }
        }

        @Override
        public synchronized void send(byte[] packet) throws IOException {
            byte[] framed = new byte[packet.length + 2];
            framed[0] = (byte) (packet.length >>> 8);
            framed[1] = (byte) packet.length;
            System.arraycopy(packet, 0, framed, 2, packet.length);
            output.write(framed);
            output.flush();
        }

        @Override
        public boolean isDatagram() { return false; }

        @Override
        public void close() {
            closing = true;
            try {
                socket.close();
            } catch (IOException ignored) {
                // already closed
            }
        }
    }
}
