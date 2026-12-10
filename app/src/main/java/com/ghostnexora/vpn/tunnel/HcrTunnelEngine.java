package com.ghostnexora.vpn.tunnel;

import com.ghostnexora.vpn.util.AppText;
import com.ghostnexora.vpn.R;

import android.content.Context;

import com.ghostnexora.vpn.data.model.ConnectionMode;
import com.ghostnexora.vpn.data.model.HcrIpProtocol;
import com.ghostnexora.vpn.data.model.HcrOptions;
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
import java.util.List;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicLong;

import kotlin.Unit;
import kotlin.jvm.functions.Function1;

/**
 * HCR (DragonCore HTTP/Custom Relay) tunnel engine.
 *
 * <p>Flow: the engine opens an HCR session against the DragonCore panel
 * (TCP, optionally TLS), then runs JSch over that session through a
 * {@link TransportSocket}. JSch opens its usual loopback SOCKS bridge
 * ({@link SshSocksServer}), which Xray's TUN routes — the same pattern as
 * SSH + SOCKS local.
 *
 * <p>One HCR session is shared by several panel connections, mirroring how
 * the reference client uses the transport:
 * <ul>
 *   <li>a short control connection for Connect (and Close at teardown),</li>
 *   <li>{@code upload} parallel upload connections, each sending Data frames
 *       with globally increasing ordinal sequences and waiting for its Ok,</li>
 *   <li>one download connection running a long-poll loop (Poll with a
 *       2-byte maxChunks payload, Ack after each delivery).</li>
 * </ul>
 *
 * <p>All framing details are verified against
 * {@code DragonCoreNEWCLI internal/hcr/server.go}; see {@link HcrFraming}.
 * The 32-byte AuthKey is sent but never validated by the reference server
 * build, so 32 random bytes are used. Mid-session transport loss surfaces
 * as end-of-stream to JSch, which disconnects — the same as a dropped TCP
 * connection in direct SSH mode. {@code retries} only covers the initial
 * transport open.
 */
public final class HcrTunnelEngine {
    /** Connects one panel socket; production code uses the protected connector. */
    public interface TransportConnector {
        Socket connect(String host, int port, int timeoutMs) throws IOException;
    }

    private final Context context;
    private final Function1<? super String, Unit> onStatus;
    private final TransportConnector connector;

    public HcrTunnelEngine(Context context, Function1<? super String, Unit> onStatus) {
        this(context, onStatus, null);
    }

    /**
     * @param connector overrides the socket source (unit tests connect plain
     *                  loopback sockets; production always uses the protected
     *                  {@link PhysicalNetworkSocketConnector}).
     */
    public HcrTunnelEngine(Context context, Function1<? super String, Unit> onStatus,
                           TransportConnector connector) {
        this.context = context != null ? context.getApplicationContext() : null;
        this.onStatus = onStatus != null ? onStatus : ignored -> Unit.INSTANCE;
        PhysicalNetworkSocketConnector socketConnector =
                new PhysicalNetworkSocketConnector(this.context, this.onStatus);
        this.connector = connector != null ? connector : socketConnector::connect;
    }

    /** Opens the HCR transport, runs SSH over it and exposes the SOCKS bridge. */
    public HcrTunnelHandle connectWithSocks(VpnProfile profile) {
        if (profile == null) throw new IllegalArgumentException("profile == null");
        if (profile.getSelectedMode() != ConnectionMode.HCR) {
            throw new IllegalArgumentException(AppText.get(R.string.hcr_01, profile.getConnectionModeLabel()));
        }
        HcrOptions options = HcrOptions.parse(profile.getPayload());
        Integer validationError = options.validationError();
        if (validationError != null) {
            throw new IllegalArgumentException(AppText.get(validationError));
        }
        HcrTransport transport;
        try {
            transport = HcrTransport.open(connector, profile, options, onStatus);
        } catch (IOException error) {
            throw new IllegalStateException(firstMessage(error, AppText.get(R.string.hcr_err_connect,
                    profile.getHost(), profile.getPort())), error);
        }
        try {
            SshTunnelEngine sshEngine = new SshTunnelEngine(context, onStatus);
            SshTunnelHandle sshHandle = sshEngine.connectWithSocks(
                    profile, new TransportSocketFactory(transport.socket()));
            return new HcrTunnelHandle(sshHandle, transport);
        } catch (Throwable error) {
            try {
                transport.close();
            } catch (Throwable ignored) {
            }
            throw error instanceof RuntimeException
                    ? (RuntimeException) error
                    : new IllegalStateException(firstMessage(error, AppText.get(R.string.hcr_err_connect,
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

/** Handle owned by {@link TunnelManager} for one active HCR tunnel. */
final class HcrTunnelHandle extends SshTunnelHandle {
    private final Closeable transport;

    HcrTunnelHandle(SshTunnelHandle sshHandle, Closeable transport) {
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

/** One HCR session: panel sockets, pump threads and the JSch-facing stream. */
final class HcrTransport implements Closeable {
    private static final int UPLOAD_QUEUE_CAPACITY = 256;
    private static final int MIN_READ_TIMEOUT_MS = 30_000;

    private final HcrTunnelEngine.TransportConnector connector;
    private final VpnProfile profile;
    private final HcrOptions options;
    private final Function1<? super String, Unit> onStatus;
    private final byte[] sessionId;
    private final byte[] authKey;
    private final List<String> addresses;
    private final int connectTimeoutMs;
    private final int readTimeoutMs;

    private final QueuedInputStream downloadInput = new QueuedInputStream();
    private final HcrOutputStream uploadOutput = new HcrOutputStream();
    private final TransportSocket socket;

    private final LinkedBlockingQueue<UploadFrame> uploadQueue =
            new LinkedBlockingQueue<>(UPLOAD_QUEUE_CAPACITY);
    private final List<Socket> uploadSockets = new ArrayList<>();
    private final List<Thread> threads = new ArrayList<>();
    private Socket downloadSocket;

    private final AtomicLong uploadSeq = new AtomicLong(0);
    private final AtomicLong uploadAcked = new AtomicLong(0);
    private final AtomicLong downloadNext = new AtomicLong(0);
    private final AtomicInteger currentBatch;
    private volatile int chunkSize = 8192;
    private volatile boolean closed;
    private volatile IOException failure;
    private final Object closeLock = new Object();

    static HcrTransport open(HcrTunnelEngine.TransportConnector connector, VpnProfile profile,
                             HcrOptions options, Function1<? super String, Unit> onStatus)
            throws IOException {
        byte[] sessionId = HcrFraming.newSessionId();
        byte[] authKey = HcrFraming.newAuthKey();
        HcrTransport transport = new HcrTransport(connector, profile, options, onStatus, sessionId, authKey);
        IOException lastFailure = null;
        long rttMs = -1;
        for (int attempt = 0; attempt <= options.getRetries(); attempt++) {
            Socket control = null;
            try {
                control = transport.openPanelSocket(transport.connectTimeoutMs);
                rttMs = transport.connectSession(control);
                break;
            } catch (IOException error) {
                lastFailure = error;
                if (control != null) {
                    try {
                        control.close();
                    } catch (IOException ignored) {
                    }
                }
                if (attempt < options.getRetries()) {
                    try {
                        Thread.sleep(1000L * (attempt + 1));
                    } catch (InterruptedException interrupted) {
                        Thread.currentThread().interrupt();
                        throw new IOException(AppText.get(R.string.hcr_err_connect,
                                profile.getHost(), profile.getPort()), interrupted);
                    }
                }
            }
        }
        if (rttMs < 0) {
            throw new IOException(AppText.get(R.string.hcr_err_connect,
                    profile.getHost(), profile.getPort()), lastFailure);
        }
        transport.chunkSize = options.effectiveChunkSize(rttMs);
        transport.status("[HCR] " + AppText.get(R.string.hcr_05, rttMs, transport.chunkSize));
        try {
            transport.startUploadConnections();
            transport.startDownloadPump();
        } catch (Throwable error) {
            try {
                transport.close();
            } catch (Throwable ignored) {
            }
            throw error instanceof IOException
                    ? (IOException) error
                    : new IOException(AppText.get(R.string.hcr_err_connect,
                    profile.getHost(), profile.getPort()), error);
        }
        return transport;
    }

    private HcrTransport(HcrTunnelEngine.TransportConnector connector, VpnProfile profile,
                         HcrOptions options, Function1<? super String, Unit> onStatus,
                         byte[] sessionId, byte[] authKey) throws IOException {
        this.connector = connector;
        this.profile = profile;
        this.options = options;
        this.onStatus = onStatus != null ? onStatus : ignored -> Unit.INSTANCE;
        this.sessionId = sessionId;
        this.authKey = authKey;
        this.addresses = resolveAddresses();
        this.connectTimeoutMs = Math.max(1, options.getConnectTimeoutSec()) * 1000;
        this.readTimeoutMs = Math.max(MIN_READ_TIMEOUT_MS, (options.getConnectTimeoutSec() + 15) * 1000);
        this.currentBatch = new AtomicInteger(Math.min(options.getBatch(), 4));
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
        if (host.isEmpty()) throw new IOException(AppText.get(R.string.hcr_err_host));
        if (!options.getResolveDns()) return Collections.singletonList(host);
        InetAddress[] all = InetAddress.getAllByName(host);
        List<String> resolved = new ArrayList<>();
        for (InetAddress address : all) {
            if (options.getIpProtocol() == HcrIpProtocol.IPV4 && !(address instanceof Inet4Address)) continue;
            if (options.getIpProtocol() == HcrIpProtocol.IPV6 && !(address instanceof Inet6Address)) continue;
            resolved.add(address.getHostAddress());
        }
        if (resolved.isEmpty()) throw new IOException(AppText.get(R.string.hcr_err_dns, host));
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
        throw new IOException(AppText.get(R.string.hcr_err_connect,
                profile.getHost(), profile.getPort()), lastFailure);
    }

    /**
     * Connect + Ping handshake on a control socket. Returns the Connect
     * round-trip in ms. The socket stays open; the caller closes it.
     */
    private long connectSession(Socket socket) throws IOException {
        // Wall clock is enough for a calibration RTT, and it keeps this
        // transport unit-testable on the JVM (android.os.SystemClock is a stub there).
        long started = System.currentTimeMillis();
        OutputStream out = socket.getOutputStream();
        InputStream in = socket.getInputStream();
        out.write(HcrFraming.encodeRequestHeader(HcrFraming.REQ_CONNECT, sessionId, authKey, 0, 0));
        out.flush();
        HcrFraming.ResponseHeader response = HcrFraming.readResponseHeader(in);
        byte[] payload = response.payloadLen > 0
                ? HcrFraming.readFully(in, response.payloadLen) : new byte[0];
        if (response.status != HcrFraming.STATUS_OK) {
            throw new IOException(AppText.get(R.string.hcr_err_handshake, response.status)
                    + " " + new String(payload, java.nio.charset.StandardCharsets.UTF_8).trim());
        }
        byte[] token = HcrFraming.mask(payload, sessionId, HcrFraming.REQ_CONNECT, 0,
                HcrFraming.DIR_RESPONSE);
        if (!HcrFraming.isValidConnectToken(token, sessionId)) {
            throw new IOException(AppText.get(R.string.hcr_err_handshake, response.status));
        }
        long rttMs = Math.max(1L, System.currentTimeMillis() - started);
        out.write(HcrFraming.encodeRequestHeader(HcrFraming.REQ_PING, sessionId, authKey, 0, 0));
        out.flush();
        HcrFraming.ResponseHeader ping = HcrFraming.readResponseHeader(in);
        if (ping.payloadLen > 0) HcrFraming.readFully(in, ping.payloadLen);
        if (ping.status != HcrFraming.STATUS_OK) {
            throw new IOException(AppText.get(R.string.hcr_err_handshake, ping.status));
        }
        return rttMs;
    }

    private void startUploadConnections() throws IOException {
        for (int index = 0; index < options.getUpload(); index++) {
            Socket socket = openPanelSocket(connectTimeoutMs);
            uploadSockets.add(socket);
            Thread thread = new Thread(() -> uploadLoop(socket), "hcr-upload-" + index);
            thread.setDaemon(true);
            thread.start();
            threads.add(thread);
        }
    }

    private void startDownloadPump() throws IOException {
        downloadSocket = openPanelSocket(connectTimeoutMs);
        Thread thread = new Thread(() -> downloadLoop(downloadSocket), "hcr-download");
        thread.setDaemon(true);
        thread.start();
        threads.add(thread);
    }

    /** One upload connection: take frames, send Data, wait for its Ok. */
    private void uploadLoop(Socket socket) {
        try {
            InputStream in = socket.getInputStream();
            OutputStream out = socket.getOutputStream();
            while (!closed && failure == null) {
                UploadFrame frame = uploadQueue.take();
                byte[] masked = HcrFraming.mask(frame.data, sessionId, HcrFraming.REQ_DATA,
                        frame.seq, HcrFraming.DIR_REQUEST);
                out.write(HcrFraming.encodeRequestHeader(HcrFraming.REQ_DATA, sessionId, authKey,
                        frame.seq, masked.length));
                out.write(masked);
                out.flush();
                HcrFraming.ResponseHeader response = HcrFraming.readResponseHeader(in);
                if (response.payloadLen > 0) HcrFraming.readFully(in, response.payloadLen);
                if (response.status != HcrFraming.STATUS_OK) {
                    fail(new IOException(AppText.get(R.string.hcr_err_upload_resp, response.status)));
                    return;
                }
                uploadAcked.accumulateAndGet(response.sequence, Math::max);
            }
        } catch (InterruptedException interrupted) {
            Thread.currentThread().interrupt();
        } catch (IOException error) {
            if (!closed) fail(error);
        }
    }

    /** Long-poll loop: Poll, feed the frames, Ack the highest delivered one. */
    private void downloadLoop(Socket socket) {
        try {
            InputStream in = socket.getInputStream();
            OutputStream out = socket.getOutputStream();
            while (!closed && failure == null) {
                long seq = downloadNext.get();
                int batch = currentBatch.get();
                byte[] pollPayload = HcrFraming.encodePollPayload(batch);
                byte[] masked = HcrFraming.mask(pollPayload, sessionId, HcrFraming.REQ_POLL,
                        seq, HcrFraming.DIR_REQUEST);
                out.write(HcrFraming.encodeRequestHeader(HcrFraming.REQ_POLL, sessionId, authKey,
                        seq, masked.length));
                out.write(masked);
                out.flush();
                HcrFraming.ResponseHeader response = HcrFraming.readResponseHeader(in);
                byte[] payload = response.payloadLen > 0
                        ? HcrFraming.readFully(in, response.payloadLen) : new byte[0];
                if (response.status == HcrFraming.STATUS_POLL_DATA) {
                    byte[] clear = HcrFraming.mask(payload, sessionId, HcrFraming.REQ_POLL,
                            seq, HcrFraming.DIR_RESPONSE);
                    byte[][] frames = HcrFraming.splitPollData(clear);
                    if (frames.length == 0) continue;
                    for (byte[] frame : frames) downloadInput.feed(frame);
                    long highest = seq + frames.length - 1;
                    downloadNext.set(seq + frames.length);
                    out.write(HcrFraming.encodeRequestHeader(HcrFraming.REQ_ACK, sessionId, authKey,
                            highest, 0));
                    out.flush();
                    HcrFraming.ResponseHeader ack = HcrFraming.readResponseHeader(in);
                    if (ack.payloadLen > 0) HcrFraming.readFully(in, ack.payloadLen);
                    if (options.getAdaptiveDownload() && frames.length >= batch) {
                        currentBatch.updateAndGet(value -> Math.min(options.getBatch(), value + 1));
                    }
                } else if (response.status == HcrFraming.STATUS_POLL_TIMEOUT) {
                    if (options.getAdaptiveDownload()) {
                        currentBatch.updateAndGet(value -> Math.max(1, value - 1));
                    }
                } else {
                    fail(new IOException(AppText.get(R.string.hcr_err_download_resp, response.status)));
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
        downloadInput.signalError(new IOException(AppText.get(R.string.hcr_err_transport), cause));
    }

    private void closeSockets() {
        for (Socket socket : uploadSockets) {
            try {
                socket.close();
            } catch (IOException ignored) {
            }
        }
        if (downloadSocket != null) {
            try {
                downloadSocket.close();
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
        try {
            Socket control = openPanelSocket(2000);
            try {
                control.setSoTimeout(3000);
                OutputStream out = control.getOutputStream();
                out.write(HcrFraming.encodeRequestHeader(HcrFraming.REQ_CLOSE, sessionId, authKey, 0, 0));
                out.flush();
                try {
                    HcrFraming.readResponseHeader(control.getInputStream());
                } catch (IOException ignored) {
                    // The server closes the connection after answering Close.
                }
            } finally {
                try {
                    control.close();
                } catch (IOException ignored) {
                }
            }
        } catch (Throwable ignored) {
            // Best-effort session close; the server reaps idle sessions.
        }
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
    private final class HcrOutputStream extends OutputStream {
        private final Object writeLock = new Object();
        private volatile boolean streamClosed;

        @Override
        public void write(int value) throws IOException {
            write(new byte[]{(byte) value}, 0, 1);
        }

        @Override
        public void write(byte[] buffer, int offset, int length) throws IOException {
            if (streamClosed) throw new IOException(AppText.get(R.string.hcr_err_transport));
            if (failure != null) throw failure;
            synchronized (writeLock) {
                int pos = offset;
                int remaining = length;
                while (remaining > 0) {
                    int take = Math.min(chunkSize, remaining);
                    byte[] chunk = new byte[take];
                    System.arraycopy(buffer, pos, chunk, 0, take);
                    UploadFrame frame = new UploadFrame(uploadSeq.getAndIncrement(), chunk);
                    try {
                        uploadQueue.put(frame);
                    } catch (InterruptedException interrupted) {
                        Thread.currentThread().interrupt();
                        throw new InterruptedIOException(AppText.get(R.string.hcr_err_transport));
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
