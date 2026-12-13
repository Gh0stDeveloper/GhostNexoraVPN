package com.ghostnexora.vpn.tunnel;

import com.jcraft.jsch.SocketFactory;

import java.io.IOException;
import java.io.InputStream;
import java.io.InterruptedIOException;
import java.io.OutputStream;
import java.net.InetAddress;
import java.net.Socket;
import java.net.SocketTimeoutException;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.TimeUnit;

/**
 * A {@link Socket} backed by an arbitrary byte stream instead of a TCP
 * connection. It lets JSch run over a tunnel transport (HCR, BHTTP) exactly
 * as if it were a plain socket: JSch 0.2.x only calls
 * {@code SocketFactory.createSocket}, {@code getInputStream},
 * {@code getOutputStream}, {@code setTcpNoDelay} and {@code setSoTimeout} on
 * it, and tolerates {@link SocketTimeoutException} from reads as a
 * keep-alive tick (see {@code Session.run}).
 *
 * <p>The input stream is fed asynchronously by the transport pump thread
 * through {@link QueuedInputStream#feed(byte[])}; reads block until data
 * arrives, throw {@link SocketTimeoutException} after the configured
 * SO_TIMEOUT, and return -1 once the transport signals end-of-stream.
 */
public final class TransportSocket extends Socket {
    private final InputStream in;
    private final OutputStream out;
    private final String remoteHost;
    private final int remotePort;
    private volatile boolean closed;
    private volatile int soTimeoutMs;

    public TransportSocket(InputStream in, OutputStream out, String remoteHost, int remotePort) {
        this.in = in;
        this.out = out;
        this.remoteHost = remoteHost != null && !remoteHost.isEmpty() ? remoteHost : "127.0.0.1";
        this.remotePort = remotePort;
    }

    @Override
    public InputStream getInputStream() {
        return in;
    }

    @Override
    public OutputStream getOutputStream() {
        return out;
    }

    @Override
    public void setSoTimeout(int timeout) {
        soTimeoutMs = timeout;
        if (in instanceof QueuedInputStream) {
            ((QueuedInputStream) in).setSoTimeout(timeout);
        }
    }

    @Override
    public int getSoTimeout() {
        return soTimeoutMs;
    }

    @Override
    public void setTcpNoDelay(boolean on) {
        // No real socket underneath; nothing to configure.
    }

    @Override
    public void setKeepAlive(boolean on) {
        // No real socket underneath; nothing to configure.
    }

    @Override
    public boolean isConnected() {
        return !closed;
    }

    @Override
    public boolean isClosed() {
        return closed;
    }

    @Override
    public InetAddress getInetAddress() {
        try {
            return InetAddress.getByName(remoteHost);
        } catch (Exception ignored) {
            return null;
        }
    }

    @Override
    public int getPort() {
        return remotePort;
    }

    @Override
    public void close() throws IOException {
        if (closed) return;
        closed = true;
        IOException failure = null;
        try {
            in.close();
        } catch (IOException error) {
            failure = error;
        }
        try {
            out.close();
        } catch (IOException error) {
            if (failure == null) failure = error;
        }
        try {
            super.close();
        } catch (IOException error) {
            if (failure == null) failure = error;
        }
        if (failure != null) throw failure;
    }
}

/** JSch {@link SocketFactory} that always returns the same {@link TransportSocket}. */
final class TransportSocketFactory implements SocketFactory {
    private final TransportSocket socket;

    TransportSocketFactory(TransportSocket socket) {
        this.socket = socket;
    }

    @Override
    public Socket createSocket(String host, int port) {
        return socket;
    }

    @Override
    public InputStream getInputStream(Socket socket) {
        return this.socket.getInputStream();
    }

    @Override
    public OutputStream getOutputStream(Socket socket) {
        return this.socket.getOutputStream();
    }
}

/**
 * Blocking {@link InputStream} fed chunk by chunk by a producer thread.
 * A read returns as soon as any bytes are available (never waits to fill
 * the caller's buffer), throws {@link SocketTimeoutException} when no data
 * arrives within the SO_TIMEOUT, and returns -1 after {@link #signalEof()}
 * once the queued bytes are drained. {@link #signalError(IOException)}
 * makes every subsequent read throw that failure.
 */
final class QueuedInputStream extends InputStream {
    private final LinkedBlockingQueue<byte[]> queue = new LinkedBlockingQueue<>();
    private volatile boolean eof;
    private volatile IOException failure;
    private volatile int soTimeoutMs;
    private byte[] current;
    private int currentPos;

    /** Enqueues one chunk for readers. Empty chunks are ignored. */
    void feed(byte[] data) {
        if (data != null && data.length > 0) {
            queue.offer(data);
        }
    }

    /** No more data will ever arrive; reads drain the queue then return -1. */
    void signalEof() {
        eof = true;
    }

    /** Fails the stream; every subsequent read throws this failure. */
    void signalError(IOException error) {
        if (error != null) {
            failure = error;
        }
    }

    void setSoTimeout(int timeoutMs) {
        soTimeoutMs = timeoutMs;
    }

    @Override
    public int read() throws IOException {
        byte[] one = new byte[1];
        int count = read(one, 0, 1);
        return count < 0 ? -1 : (one[0] & 0xFF);
    }

    @Override
    public int read(byte[] buffer, int offset, int length) throws IOException {
        if (buffer == null) throw new NullPointerException("buffer == null");
        if (offset < 0 || length < 0 || offset + length > buffer.length) {
            throw new IndexOutOfBoundsException("offset=" + offset + " length=" + length);
        }
        if (length == 0) return 0;
        if (failure != null) throw failure;
        if (current != null && currentPos < current.length) {
            return serveCurrent(buffer, offset, length);
        }
        while (true) {
            if (failure != null) throw failure;
            byte[] next;
            try {
                if (soTimeoutMs > 0) {
                    next = queue.poll(soTimeoutMs, TimeUnit.MILLISECONDS);
                } else {
                    next = queue.take();
                }
            } catch (InterruptedException interrupted) {
                Thread.currentThread().interrupt();
                throw new InterruptedIOException("interrupted while waiting for tunnel data");
            }
            if (next == null) {
                if (eof) return -1;
                throw new SocketTimeoutException("read timed out");
            }
            current = next;
            currentPos = 0;
            return serveCurrent(buffer, offset, length);
        }
    }

    private int serveCurrent(byte[] buffer, int offset, int length) {
        int available = current.length - currentPos;
        int count = Math.min(available, length);
        System.arraycopy(current, currentPos, buffer, offset, count);
        currentPos += count;
        if (currentPos >= current.length) {
            current = null;
            currentPos = 0;
        }
        return count;
    }

    @Override
    public int available() {
        if (current != null) return current.length - currentPos;
        return 0;
    }

    @Override
    public void close() {
        eof = true;
    }
}
