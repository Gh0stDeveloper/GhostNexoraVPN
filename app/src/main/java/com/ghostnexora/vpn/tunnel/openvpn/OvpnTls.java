package com.ghostnexora.vpn.tunnel.openvpn;

import java.io.ByteArrayOutputStream;
import java.nio.ByteBuffer;
import java.util.ArrayList;
import java.util.List;

import javax.net.ssl.SNIHostName;
import javax.net.ssl.SSLContext;
import javax.net.ssl.SSLEngine;
import javax.net.ssl.SSLEngineResult;
import javax.net.ssl.SSLException;
import javax.net.ssl.SSLParameters;

/**
 * TLS client running over the OpenVPN reliable control channel. Ciphertext
 * produced by the engine is collected for transmission; ciphertext received
 * in control packets is fed back in order.
 */
final class OvpnTls {
    private final SSLEngine engine;
    private ByteBuffer netIn;
    private ByteBuffer appIn;
    private final ByteArrayOutputStream netOut = new ByteArrayOutputStream();
    private final ByteArrayOutputStream plaintextIn = new ByteArrayOutputStream();
    private final List<byte[]> pendingWrites = new ArrayList<>();
    private boolean handshakeDone;

    OvpnTls(SSLContext context) throws SSLException {
        this(context, null, 0);
    }

    /**
     * @param sniHost host name sent as SNI in the ClientHello, or null for no
     *                SNI (the pre-SNI behaviour). An IP literal or an invalid
     *                host name fails fast instead of sending a broken SNI.
     */
    OvpnTls(SSLContext context, String sniHost, int port) throws SSLException {
        String sni = sniHost == null || sniHost.trim().isEmpty() ? null : sniHost.trim();
        if (sni != null) {
            engine = context.createSSLEngine(sni, port);
            try {
                SSLParameters parameters = engine.getSSLParameters();
                parameters.setServerNames(java.util.Collections.singletonList(new SNIHostName(sni)));
                engine.setSSLParameters(parameters);
            } catch (IllegalArgumentException error) {
                throw new SSLException(OvpnText.get("ov_tls_02", sni), error);
            }
        } else {
            engine = context.createSSLEngine();
        }
        engine.setUseClientMode(true);
        List<String> protocols = new ArrayList<>();
        for (String protocol : engine.getSupportedProtocols()) {
            if (protocol.equals("TLSv1.3") || protocol.equals("TLSv1.2")) protocols.add(protocol);
        }
        if (!protocols.isEmpty()) engine.setEnabledProtocols(protocols.toArray(new String[0]));
        int packet = engine.getSession().getPacketBufferSize();
        int application = engine.getSession().getApplicationBufferSize();
        netIn = ByteBuffer.allocate(packet * 2);
        appIn = ByteBuffer.allocate(application + 64);
        engine.beginHandshake();
    }

    boolean isHandshakeDone() { return handshakeDone; }

    String describe() {
        return engine.getSession().getProtocol();
    }

    /** Ciphertext received from the server, in order. */
    void feed(byte[] data) throws SSLException {
        if (netIn.remaining() < data.length) {
            ByteBuffer larger = ByteBuffer.allocate(netIn.position() + data.length + 4096);
            netIn.flip();
            larger.put(netIn);
            netIn = larger;
        }
        netIn.put(data);
        drive();
    }

    /** Plaintext to send once the handshake allows it. */
    void write(byte[] plaintext) throws SSLException {
        pendingWrites.add(plaintext);
        drive();
    }

    /** Ciphertext waiting to be sent in control packets. */
    byte[] takeOutgoing() {
        byte[] out = netOut.toByteArray();
        netOut.reset();
        return out;
    }

    /** Plaintext received from the server. */
    byte[] takeIncoming() {
        byte[] out = plaintextIn.toByteArray();
        plaintextIn.reset();
        return out;
    }

    void start() throws SSLException {
        drive();
    }

    void close() {
        try {
            engine.closeOutbound();
        } catch (Throwable ignored) {
            // nothing to release
        }
    }

    private void drive() throws SSLException {
        boolean progress = true;
        while (progress) {
            progress = false;
            SSLEngineResult.HandshakeStatus status = engine.getHandshakeStatus();
            if (status == SSLEngineResult.HandshakeStatus.NEED_TASK) {
                Runnable task;
                while ((task = engine.getDelegatedTask()) != null) task.run();
                progress = true;
                continue;
            }
            boolean handshaking = status != SSLEngineResult.HandshakeStatus.NOT_HANDSHAKING
                    && status != SSLEngineResult.HandshakeStatus.FINISHED;
            if (status == SSLEngineResult.HandshakeStatus.NEED_WRAP
                    || (!handshaking && !pendingWrites.isEmpty())) {
                if (wrap()) progress = true;
            }
            if (netIn.position() > 0 && engine.getHandshakeStatus() != SSLEngineResult.HandshakeStatus.NEED_WRAP
                    && engine.getHandshakeStatus() != SSLEngineResult.HandshakeStatus.NEED_TASK) {
                if (unwrap()) progress = true;
            }
        }
    }

    private boolean wrap() throws SSLException {
        ByteBuffer source;
        if (!pendingWrites.isEmpty() && handshakeDone) {
            source = ByteBuffer.wrap(pendingWrites.get(0));
        } else {
            source = ByteBuffer.allocate(0);
        }
        ByteBuffer out = ByteBuffer.allocate(engine.getSession().getPacketBufferSize() + 64);
        SSLEngineResult result = engine.wrap(source, out);
        noteFinished(result);
        if (result.getStatus() == SSLEngineResult.Status.CLOSED) throw new SSLException(OvpnText.get("ov_tls_01"));
        out.flip();
        if (out.hasRemaining()) netOut.write(out.array(), 0, out.limit());
        if (!pendingWrites.isEmpty() && handshakeDone && !source.hasRemaining()) pendingWrites.remove(0);
        else if (!pendingWrites.isEmpty() && handshakeDone && source.position() > 0) {
            byte[] rest = new byte[source.remaining()];
            source.get(rest);
            pendingWrites.set(0, rest);
        }
        return result.bytesProduced() > 0 || result.bytesConsumed() > 0;
    }

    private boolean unwrap() throws SSLException {
        netIn.flip();
        SSLEngineResult result;
        try {
            result = engine.unwrap(netIn, appIn);
        } finally {
            netIn.compact();
        }
        noteFinished(result);
        switch (result.getStatus()) {
            case BUFFER_OVERFLOW: {
                ByteBuffer larger = ByteBuffer.allocate(appIn.capacity() * 2);
                appIn.flip();
                larger.put(appIn);
                appIn = larger;
                return true;
            }
            case BUFFER_UNDERFLOW:
                return false;
            case CLOSED:
                throw new SSLException(OvpnText.get("ov_tls_01"));
            default:
                break;
        }
        if (appIn.position() > 0) {
            appIn.flip();
            byte[] data = new byte[appIn.remaining()];
            appIn.get(data);
            plaintextIn.write(data, 0, data.length);
            appIn.clear();
        }
        return result.bytesConsumed() > 0 || result.bytesProduced() > 0;
    }

    private void noteFinished(SSLEngineResult result) {
        if (result.getHandshakeStatus() == SSLEngineResult.HandshakeStatus.FINISHED) handshakeDone = true;
        if (!handshakeDone && engine.getHandshakeStatus() == SSLEngineResult.HandshakeStatus.NOT_HANDSHAKING
                && result.bytesProduced() + result.bytesConsumed() > 0 && engine.getSession().isValid()
                && !engine.getSession().getCipherSuite().contains("NULL")) {
            handshakeDone = true;
        }
    }
}
