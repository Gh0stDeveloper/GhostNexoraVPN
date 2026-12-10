package com.ghostnexora.vpn.tunnel;

import com.ghostnexora.vpn.util.AppText;
import com.ghostnexora.vpn.R;

import android.content.Context;

import com.ghostnexora.vpn.data.model.BhttpOptions;
import com.ghostnexora.vpn.data.model.ConnectionMode;
import com.ghostnexora.vpn.data.model.VpnProfile;

import java.io.Closeable;
import java.io.IOException;
import java.io.InputStream;
import java.io.InterruptedIOException;
import java.io.OutputStream;
import java.net.Inet4Address;
import java.net.Inet6Address;
import java.net.InetAddress;
import java.net.Socket;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.atomic.AtomicLong;

import kotlin.Unit;
import kotlin.jvm.functions.Function1;

/**
 * BHTTP (DragonCore binary HTTP transport) tunnel engine.
 *
 * <p>Flow: the engine probes the panel (BHP2 first, then BHP1) on a short
 * connection, then runs JSch over a BHTTP session through a
 * {@link TransportSocket}. JSch opens its usual loopback SOCKS bridge
 * ({@link SshSocksServer}), which Xray's TUN routes — the same pattern as
 * SSH + SOCKS local.
 *
 * <p>Two paths, both verified against
 * {@code DragonCoreNEWCLI internal/bhttp/server.go}:
 * <ul>
 *   <li>v2 (BHP2 capability with the lanes feature): {@code upSlots} upload
 *       lanes and {@code downSlots} download lanes, each on its own socket,
 *       attached with a BLN2 hello. Upload frames carry globally increasing
 *       ordinal sequences; download lanes poll with ModeDownload and ACK
 *       each frame.</li>
 *   <li>v1 (BHP1 probe only): one upload connection (empty Upload with Seq 0
 *       opens the target, then data frames with ordinal sequences) and one
 *       download connection (Batch requests of up to 4 chunks, ACK after
 *       each batch). Two connections are used on purpose: sharing one
 *       socket between an upload thread and a download thread would mix
 *       up their responses, because the server answers frames strictly in
 *       arrival order.</li>
 * </ul>
 *
 * <p>JTHCP: the flag is stored in {@link BhttpOptions} and passed into the
 * framing builders, but no wire mapping for it is verified (the string
 * appears nowhere in the DragonCore server sources), so the builders emit
 * no byte for it. See {@link BhttpFraming}.
 *
 * <p>Mid-session transport loss surfaces as end-of-stream to JSch, which
 * disconnects — the same as a dropped TCP connection in direct SSH mode.
 * {@code retries} only covers the initial probe/open.
 */
public final class BhttpTunnelEngine {
    /** Connects one panel socket; production code uses the protected connector. */
    public interface TransportConnector {
        Socket connect(String host, int port, int timeoutMs) throws IOException;
    }

    private final Context context;
    private final Function1<? super String, Unit> onStatus;
    private final TransportConnector connector;

    public BhttpTunnelEngine(Context context, Function1<? super String, Unit> onStatus) {
        this(context, onStatus, null);
    }

    /**
     * @param connector overrides the socket source (unit tests connect plain
     *                  loopback sockets; production always uses the protected
     *                  {@link PhysicalNetworkSocketConnector}).
     */
    public BhttpTunnelEngine(Context context, Function1<? super String, Unit> onStatus,
                             TransportConnector connector) {
        this.context = context != null ? context.getApplicationContext() : null;
        this.onStatus = onStatus != null ? onStatus : ignored -> Unit.INSTANCE;
        PhysicalNetworkSocketConnector socketConnector =
                new PhysicalNetworkSocketConnector(this.context, this.onStatus);
        this.connector = connector != null ? connector : socketConnector::connect;
    }

    /** Opens the BHTTP transport, runs SSH over it and exposes the SOCKS bridge. */
    public BhttpTunnelHandle connectWithSocks(VpnProfile profile) {
        if (profile == null) throw new IllegalArgumentException("profile == null");
        if (profile.getSelectedMode() != ConnectionMode.BHTTP) {
            throw new IllegalArgumentException(AppText.get(R.string.bhttp_01, profile.getConnectionModeLabel()));
        }
        BhttpOptions options = BhttpOptions.parse(profile.getPayload());
        Integer validationError = options.validationError();
        if (validationError != null) {
            throw new IllegalArgumentException(AppText.get(validationError));
        }
        BhttpTransport transport;
        try {
            transport = BhttpTransport.open(connector, profile, options, onStatus);
        } catch (IOException error) {
            throw new IllegalStateException(firstMessage(error, AppText.get(R.string.bhttp_err_connect,
                    profile.getHost(), profile.getPort())), error);
        }
        try {
            SshTunnelEngine sshEngine = new SshTunnelEngine(context, onStatus);
            SshTunnelHandle sshHandle = sshEngine.connectWithSocks(
                    profile, new TransportSocketFactory(transport.socket()));
            return new BhttpTunnelHandle(sshHandle, transport);
        } catch (Throwable error) {
            try {
                transport.close();
            } catch (Throwable ignored) {
            }
            throw error instanceof RuntimeException
                    ? (RuntimeException) error
                    : new IllegalStateException(firstMessage(error, AppText.get(R.string.bhttp_err_connect,
                    profile.getHost(), profile.getPort())), error);
        }
    }

    private static String firstMessage(Throwable error, String fallback) {
        Throwable current = error;
        while (current != null) {
            if (current.getMessage() != null && !current.getMessage().trim().isEmpty()) {
                return current.getMessage().replace('\n', ' ').trim();
            }
            current = current.getCause();
        }
        return fallback;
    }
}

/** Handle owned by {@link TunnelManager} for one active BHTTP tunnel. */
final class BhttpTunnelHandle extends SshTunnelHandle {
    private final Closeable transport;

    BhttpTunnelHandle(SshTunnelHandle sshHandle, Closeable transport) {
        super(sshHandle.getSession(), sshHandle.getSocksServer());
        this.transport = transport;
    }

    @Override
    public void close() {
        try {
            super.close();
        } catch (Throwable ignored) {
        }
        try {
            transport.close();
        } catch (Throwable ignored) {
        }
    }
}

/** One BHTTP session: panel sockets, pump threads and the JSch-facing stream. */
final class BhttpTransport implements Closeable {
    private static final int UPLOAD_QUEUE_CAPACITY = 256;
    private static final int UPLOAD_CHUNK_SIZE = 16384;
    private static final int MIN_READ_TIMEOUT_MS = 30_000;
    /** Frames per Batch request on the v1 download connection. */
    private static final int V1_BATCH_COUNT = 4;

    private final BhttpTunnelEngine.TransportConnector connector;
    private final VpnProfile profile;
    private final BhttpOptions options;
    private final Function1<? super String, Unit> onStatus;
    private final byte[] sessionId;
    private final List<String> addresses;
    private final int connectTimeoutMs;
    private final int readTimeoutMs;
    private final boolean version2;

    private final QueuedInputStream downloadInput = new QueuedInputStream();
    private final BhttpOutputStream uploadOutput = new BhttpOutputStream();
    private final TransportSocket socket;

    private final LinkedBlockingQueue<UploadFrame> uploadQueue =
            new LinkedBlockingQueue<>(UPLOAD_QUEUE_CAPACITY);
    private final List<Socket> sockets = new ArrayList<>();
    private final List<Thread> threads = new ArrayList<>();

    private final AtomicLong uploadSeq = new AtomicLong(0);
    private final AtomicLong uploadAcked = new AtomicLong(-1);
    private final AtomicLong downloadNext = new AtomicLong(0);
    /** Serializes claim + send of download requests so they reach the server in order. */
    private final Object downloadClaimLock = new Object();
    /**
     * Lanes run in parallel, so download responses can arrive out of order.
     * The JSch-facing stream and the server ACKs must both see sequences in
     * order (the server drops cached frames at or below an ACKed sequence),
     * so each lane waits its turn before feeding and ACKing its chunk.
     */
    private final AtomicLong downloadDeliverNext = new AtomicLong(0);
    private final Map<Long, byte[]> downloadPending = new HashMap<>();
    private final Object downloadFeedLock = new Object();
    private volatile boolean closed;
    private volatile IOException failure;
    private final Object closeLock = new Object();

    static BhttpTransport open(BhttpTunnelEngine.TransportConnector connector, VpnProfile profile,
                               BhttpOptions options, Function1<? super String, Unit> onStatus)
            throws IOException {
        byte[] sessionId = BhttpFraming.newSessionId();
        IOException lastFailure = null;
        BhttpFraming.Bhp2Capability capability = null;
        for (int attempt = 0; attempt <= options.getRetries(); attempt++) {
            Socket probeSocket = null;
            try {
                BhttpTransport probe = new BhttpTransport(connector, profile, options, onStatus,
                        sessionId, false);
                probeSocket = probe.openPanelSocket(probe.connectTimeoutMs);
                capability = probe.probeV2(probeSocket);
                if (capability == null) {
                    try {
                        probeSocket.close();
                    } catch (IOException ignored) {
                    }
                    probeSocket = probe.openPanelSocket(probe.connectTimeoutMs);
                    if (!probe.probeV1(probeSocket)) {
                        throw new IOException(AppText.get(R.string.bhttp_err_no_server,
                                profile.getHost(), profile.getPort()));
                    }
                }
                break;
            } catch (IOException error) {
                lastFailure = error;
                capability = null;
                if (attempt < options.getRetries()) {
                    try {
                        Thread.sleep(1000L * (attempt + 1));
                    } catch (InterruptedException interrupted) {
                        Thread.currentThread().interrupt();
                        throw new IOException(AppText.get(R.string.bhttp_err_connect,
                                profile.getHost(), profile.getPort()), interrupted);
                    }
                }
            } finally {
                if (probeSocket != null) {
                    try {
                        probeSocket.close();
                    } catch (IOException ignored) {
                    }
                }
            }
        }
        if (capability == null && lastFailure != null) {
            throw new IOException(AppText.get(R.string.bhttp_err_connect,
                    profile.getHost(), profile.getPort()), lastFailure);
        }
        boolean version2 = capability != null && capability.supportsLanes();
        BhttpTransport transport = new BhttpTransport(connector, profile, options, onStatus,
                sessionId, version2);
        transport.status("[BHTTP] " + AppText.get(version2
                ? R.string.bhttp_05 : R.string.bhttp_06));
        try {
            if (version2) {
                transport.startV2Lanes(capability);
            } else {
                transport.startV1Connections();
            }
        } catch (Throwable error) {
            try {
                transport.close();
            } catch (Throwable ignored) {
            }
            throw error instanceof IOException
                    ? (IOException) error
                    : new IOException(AppText.get(R.string.bhttp_err_connect,
                    profile.getHost(), profile.getPort()), error);
        }
        return transport;
    }

    private BhttpTransport(BhttpTunnelEngine.TransportConnector connector, VpnProfile profile,
                           BhttpOptions options, Function1<? super String, Unit> onStatus,
                           byte[] sessionId, boolean version2) throws IOException {
        this.connector = connector;
        this.profile = profile;
        this.options = options;
        this.onStatus = onStatus != null ? onStatus : ignored -> Unit.INSTANCE;
        this.sessionId = sessionId;
        this.version2 = version2;
        this.addresses = resolveAddresses();
        this.connectTimeoutMs = Math.max(1, options.getConnectTimeoutSec()) * 1000;
        this.readTimeoutMs = Math.max(MIN_READ_TIMEOUT_MS, (options.getConnectTimeoutSec() + 15) * 1000);
        this.socket = new TransportSocket(downloadInput, uploadOutput,
                profile.getHost().trim(), profile.getPort());
    }

    TransportSocket socket() {
        return socket;
    }

    boolean isAlive() {
        return !closed && failure == null;
    }

    private List<String> resolveAddresses() throws IOException {
        String host = profile.getHost().trim();
        if (host.isEmpty()) throw new IOException(AppText.get(R.string.bhttp_err_host));
        if (!options.getResolveDns()) return Collections.singletonList(host);
        InetAddress[] all = InetAddress.getAllByName(host);
        List<String> resolved = new ArrayList<>();
        for (InetAddress address : all) {
            // BHTTP has no IP-family option; prefer IPv4 first (connector order).
            if (address instanceof Inet4Address) resolved.add(0, address.getHostAddress());
            else if (address instanceof Inet6Address) resolved.add(address.getHostAddress());
        }
        if (resolved.isEmpty()) throw new IOException(AppText.get(R.string.bhttp_err_dns, host));
        return resolved;
    }

    /** Opens one TCP (optionally TLS) socket to the panel, trying each address. */
    private Socket openPanelSocket(int timeoutMs) throws IOException {
        IOException lastFailure = null;
        for (String address : addresses) {
            try {
                Socket socket = connector.connect(address, profile.getPort(), timeoutMs);
                socket.setTcpNoDelay(true);
                socket.setSoTimeout(readTimeoutMs);
                if (options.getUseTls()) {
                    String sni = profile.getSni().trim().isEmpty()
                            ? profile.getHost().trim() : profile.getSni().trim();
                    socket = TlsTransport.upgrade(socket, profile.getHost().trim(), profile.getPort(),
                            sni, profile.getSelectedTlsVerificationMode());
                    socket.setSoTimeout(readTimeoutMs);
                }
                return socket;
            } catch (Exception error) {
                lastFailure = error instanceof IOException
                        ? (IOException) error
                        : new IOException(error.getMessage(), error);
            }
        }
        throw new IOException(AppText.get(R.string.bhttp_err_connect,
                profile.getHost(), profile.getPort()), lastFailure);
    }

    /**
     * BHP2 capability probe on an already-open socket. Returns the capability
     * when the server answers a valid BHP2 response, null when it answers an
     * error (v1-only server). The socket is left open; the caller closes it.
     */
    private BhttpFraming.Bhp2Capability probeV2(Socket socket) throws IOException {
        byte[] plain = BhttpFraming.buildBhp2ProbePayload(options.getJthcp());
        byte[] encrypted = BhttpFraming.crypt(plain, sessionId, BhttpFraming.MODE_PROBE, 0, false);
        byte[] frame = BhttpFraming.encodeRequest(BhttpFraming.MODE_PROBE, sessionId, 0,
                encrypted.length, encrypted);
        OutputStream out = socket.getOutputStream();
        out.write(frame);
        out.flush();
        BhttpFraming.StatusResponse response =
                BhttpFraming.readStatusResponse(socket.getInputStream());
        if (response.status != BhttpFraming.STATUS_OK) return null;
        byte[] clear = BhttpFraming.crypt(response.body, sessionId, BhttpFraming.MODE_PROBE, 0, true);
        try {
            return BhttpFraming.parseBhp2Response(clear);
        } catch (IOException ignored) {
            return null;
        }
    }

    /** BHP1 probe on an already-open socket. The caller closes the socket. */
    private boolean probeV1(Socket socket) throws IOException {
        byte[] plain = BhttpFraming.buildBhp1ProbePayload(options.getJthcp());
        byte[] encrypted = BhttpFraming.crypt(plain, sessionId, BhttpFraming.MODE_PROBE, 0, false);
        byte[] frame = BhttpFraming.encodeRequest(BhttpFraming.MODE_PROBE, sessionId, 0,
                encrypted.length, encrypted);
        OutputStream out = socket.getOutputStream();
        out.write(frame);
        out.flush();
        BhttpFraming.StatusResponse response =
                BhttpFraming.readStatusResponse(socket.getInputStream());
        if (response.status != BhttpFraming.STATUS_OK) return false;
        byte[] clear = BhttpFraming.crypt(response.body, sessionId, BhttpFraming.MODE_PROBE, 0, true);
        return BhttpFraming.isValidBhp1Response(clear, options.getJthcp());
    }

    private void startV2Lanes(BhttpFraming.Bhp2Capability capability) throws IOException {
        int maxLanes = capability.maxLanes > 0 ? capability.maxLanes : BhttpFraming.V2_MAX_LANES;
        int upLanes = Math.min(options.getUpSlots(), maxLanes);
        int downLanes = Math.min(options.getDownSlots(), maxLanes);
        for (int index = 0; index < upLanes; index++) {
            Socket lane = openPanelSocket(connectTimeoutMs);
            attachLane(lane, BhttpFraming.LANE_UPLOAD, index + 1);
            sockets.add(lane);
            Thread thread = new Thread(() -> uploadLoop(lane), "bhttp-upload-lane-" + index);
            thread.setDaemon(true);
            thread.start();
            threads.add(thread);
        }
        for (int index = 0; index < downLanes; index++) {
            Socket lane = openPanelSocket(connectTimeoutMs);
            attachLane(lane, BhttpFraming.LANE_DOWNLOAD, upLanes + index + 1);
            sockets.add(lane);
            Thread thread = new Thread(() -> downloadLaneLoop(lane), "bhttp-download-lane-" + index);
            thread.setDaemon(true);
            thread.start();
            threads.add(thread);
        }
    }

    /** Sends a BLN2 hello on a fresh socket and validates the BOK2 welcome. */
    private void attachLane(Socket socket, int role, int laneId) throws IOException {
        long seq = laneId;
        byte[] plain = BhttpFraming.buildLaneHello(role, false, laneId, options.getJthcp());
        byte[] encrypted = BhttpFraming.crypt(plain, sessionId, BhttpFraming.MODE_LANE, seq, false);
        byte[] frame = BhttpFraming.encodeRequest(BhttpFraming.MODE_LANE, sessionId, seq,
                encrypted.length, encrypted);
        OutputStream out = socket.getOutputStream();
        out.write(frame);
        out.flush();
        BhttpFraming.StatusResponse response =
                BhttpFraming.readStatusResponse(socket.getInputStream());
        if (response.status != BhttpFraming.STATUS_OK) {
            throw new IOException(AppText.get(R.string.bhttp_err_lane, response.status));
        }
        byte[] clear = BhttpFraming.crypt(response.body, sessionId, BhttpFraming.MODE_LANE, seq, true);
        BhttpFraming.parseLaneWelcome(clear);
    }

    private void startV1Connections() throws IOException {
        Socket uploadSocket = openPanelSocket(connectTimeoutMs);
        sockets.add(uploadSocket);
        sendUploadFrame(uploadSocket, 0, new byte[0]);
        Thread uploadThread = new Thread(() -> uploadLoop(uploadSocket), "bhttp-upload-v1");
        uploadThread.setDaemon(true);
        uploadThread.start();
        threads.add(uploadThread);

        Socket downloadSocket = openPanelSocket(connectTimeoutMs);
        sockets.add(downloadSocket);
        Thread downloadThread = new Thread(() -> downloadV1Loop(downloadSocket), "bhttp-download-v1");
        downloadThread.setDaemon(true);
        downloadThread.start();
        threads.add(downloadThread);
    }

    /** Sends one Upload frame and validates its status response. */
    private void sendUploadFrame(Socket socket, long seq, byte[] data) throws IOException {
        byte[] encrypted = BhttpFraming.crypt(data, sessionId, BhttpFraming.MODE_UPLOAD, seq, false);
        byte[] frame = BhttpFraming.encodeRequest(BhttpFraming.MODE_UPLOAD, sessionId, seq,
                encrypted.length, encrypted);
        OutputStream out = socket.getOutputStream();
        out.write(frame);
        out.flush();
        BhttpFraming.StatusResponse response =
                BhttpFraming.readStatusResponse(socket.getInputStream());
        if (response.status != BhttpFraming.STATUS_OK) {
            throw new IOException(AppText.get(R.string.bhttp_err_upload_resp, response.status));
        }
        if (version2 && response.body != null && response.body.length == 9) {
            long committed = BhttpFraming.parseUploadAck(response.body);
            if (committed >= 0) uploadAcked.accumulateAndGet(committed, Math::max);
        }
    }

    /** One upload lane/connection: take frames, send Upload, wait for its Ok. */
    private void uploadLoop(Socket socket) {
        try {
            while (!closed && failure == null) {
                UploadFrame frame = uploadQueue.take();
                sendUploadFrame(socket, frame.seq, frame.data);
            }
        } catch (InterruptedException interrupted) {
            Thread.currentThread().interrupt();
        } catch (IOException error) {
            if (!closed) fail(error);
        }
    }

    /** v2 download lane: Download one frame at a time, ACK each one. */
    private void downloadLaneLoop(Socket socket) {
        try {
            InputStream in = socket.getInputStream();
            OutputStream out = socket.getOutputStream();
            while (!closed && failure == null) {
                long seq;
                synchronized (downloadClaimLock) {
                    seq = downloadNext.getAndIncrement();
                    byte[] frame = BhttpFraming.encodeRequest(BhttpFraming.MODE_DOWNLOAD, sessionId,
                            seq, BhttpFraming.DOWNLOAD_CHUNK, null);
                    out.write(frame);
                    out.flush();
                }
                BhttpFraming.DownloadResponse response = BhttpFraming.readDownloadResponse(
                        in, sessionId, BhttpFraming.MODE_DOWNLOAD, seq);
                // Responses from parallel lanes can arrive out of order;
                // wait our turn so the stream and the ACKs stay in order.
                byte[] data = response.data;
                synchronized (downloadFeedLock) {
                    downloadPending.put(seq, data);
                    while (!closed && downloadDeliverNext.get() != seq) {
                        try {
                            downloadFeedLock.wait();
                        } catch (InterruptedException interrupted) {
                            Thread.currentThread().interrupt();
                            return;
                        }
                    }
                    if (closed) return;
                    downloadPending.remove(seq);
                    if (data.length > 0) downloadInput.feed(data);
                    downloadDeliverNext.incrementAndGet();
                    downloadFeedLock.notifyAll();
                }
                byte[] ack = BhttpFraming.encodeRequest(BhttpFraming.MODE_ACK, sessionId, seq, 0, null);
                out.write(ack);
                out.flush();
                BhttpFraming.StatusResponse ackResponse = BhttpFraming.readStatusResponse(in);
                if (ackResponse.status != BhttpFraming.STATUS_OK) {
                    fail(new IOException(AppText.get(R.string.bhttp_err_ack_resp, ackResponse.status)));
                    return;
                }
            }
        } catch (IOException error) {
            if (!closed) fail(error);
        }
    }

    /** v1 download connection: Batch requests, feed the chunks, ACK the batch. */
    private void downloadV1Loop(Socket socket) {
        try {
            InputStream in = socket.getInputStream();
            OutputStream out = socket.getOutputStream();
            while (!closed && failure == null) {
                long base;
                synchronized (downloadClaimLock) {
                    base = downloadNext.getAndAdd(V1_BATCH_COUNT);
                    byte[] plain = BhttpFraming.buildBatchPayload(
                            BhttpFraming.DOWNLOAD_CHUNK, V1_BATCH_COUNT);
                    byte[] encrypted = BhttpFraming.crypt(plain, sessionId,
                            BhttpFraming.MODE_BATCH, base, false);
                    byte[] frame = BhttpFraming.encodeRequest(BhttpFraming.MODE_BATCH, sessionId,
                            base, encrypted.length, encrypted);
                    out.write(frame);
                    out.flush();
                }
                for (int offset = 0; offset < V1_BATCH_COUNT; offset++) {
                    BhttpFraming.DownloadResponse response = BhttpFraming.readDownloadResponse(
                            in, sessionId, BhttpFraming.MODE_BATCH, base + offset);
                    if (response.data.length > 0) downloadInput.feed(response.data);
                }
                byte[] ack = BhttpFraming.encodeRequest(BhttpFraming.MODE_ACK, sessionId,
                        base + V1_BATCH_COUNT - 1, 0, null);
                out.write(ack);
                out.flush();
                BhttpFraming.StatusResponse ackResponse = BhttpFraming.readStatusResponse(in);
                if (ackResponse.status != BhttpFraming.STATUS_OK) {
                    fail(new IOException(AppText.get(R.string.bhttp_err_ack_resp, ackResponse.status)));
                    return;
                }
            }
        } catch (IOException error) {
            if (!closed) fail(error);
        }
    }

    private void fail(IOException cause) {
        if (failure == null) failure = cause;
        closeSockets();
        downloadInput.signalError(new IOException(AppText.get(R.string.bhttp_err_transport), cause));
    }

    private void closeSockets() {
        for (Socket socket : sockets) {
            try {
                socket.close();
            } catch (IOException ignored) {
            }
        }
    }

    @Override
    public void close() {
        synchronized (closeLock) {
            if (closed) return;
            closed = true;
        }
        for (Thread thread : threads) thread.interrupt();
        // BHTTP has no close frame; sessions expire server-side.
        closeSockets();
        uploadOutput.markClosed();
        downloadInput.signalEof();
    }

    private void status(String message) {
        onStatus.invoke(message);
    }

    private static final class UploadFrame {
        final long seq;
        final byte[] data;

        UploadFrame(long seq, byte[] data) {
            this.seq = seq;
            this.data = data;
        }
    }

    /** JSch-facing output: splits writes into upload frames and queues them. */
    private final class BhttpOutputStream extends OutputStream {
        private final Object writeLock = new Object();
        private volatile boolean streamClosed;

        @Override
        public void write(int value) throws IOException {
            write(new byte[]{(byte) value}, 0, 1);
        }

        @Override
        public void write(byte[] buffer, int offset, int length) throws IOException {
            if (streamClosed) throw new IOException(AppText.get(R.string.bhttp_err_transport));
            if (failure != null) throw failure;
            synchronized (writeLock) {
                int pos = offset;
                int remaining = length;
                while (remaining > 0) {
                    int take = Math.min(UPLOAD_CHUNK_SIZE, remaining);
                    byte[] chunk = new byte[take];
                    System.arraycopy(buffer, pos, chunk, 0, take);
                    UploadFrame frame = new UploadFrame(uploadSeq.getAndIncrement(), chunk);
                    try {
                        uploadQueue.put(frame);
                    } catch (InterruptedException interrupted) {
                        Thread.currentThread().interrupt();
                        throw new InterruptedIOException(AppText.get(R.string.bhttp_err_transport));
                    }
                    pos += take;
                    remaining -= take;
                }
            }
        }

        @Override
        public void close() {
            streamClosed = true;
        }

        void markClosed() {
            streamClosed = true;
        }
    }
}
