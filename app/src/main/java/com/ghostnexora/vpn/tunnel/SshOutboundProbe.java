package com.ghostnexora.vpn.tunnel;

import com.ghostnexora.vpn.util.AppText;
import com.ghostnexora.vpn.R;

import java.io.BufferedInputStream;
import java.io.IOException;
import java.net.InetSocketAddress;
import java.net.Proxy;
import java.net.Socket;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.util.concurrent.TimeUnit;

import javax.net.ssl.SSLParameters;
import javax.net.ssl.SSLSocket;
import javax.net.ssl.SSLSocketFactory;

/** Checks the already authenticated loopback bridge without starting another SSH session. */
final class SshOutboundProbe {
    // Zero-balance carrier links are slow and bursty: a healthy tunnel can
    // need several seconds for the TLS handshake alone (3.4 s observed on
    // Telcel), so a single 4 s attempt used to kill working connections
    // with ROUTE-DATA-204. Retry a few rounds inside a total budget.
    private static final int IO_TIMEOUT_MS = 8_000;
    private static final int ROUNDS = 3;
    private static final long TOTAL_BUDGET_MS = 30_000L;
    private static final long ROUND_PAUSE_MS = 1_500L;

    private SshOutboundProbe() { }

    static OutboundCheck verify(int socksPort) throws IOException {
        IOException failure = null;
        long deadline = System.nanoTime() + TimeUnit.MILLISECONDS.toNanos(TOTAL_BUDGET_MS);
        for (int round = 0; round < ROUNDS; round++) {
            for (String url : XrayCoreEngine.CONNECTIVITY_TEST_URLS) {
                if (Thread.currentThread().isInterrupted()) throw new IOException(AppText.get(R.string.probe_01));
                long remainingMs = TimeUnit.NANOSECONDS.toMillis(deadline - System.nanoTime());
                if (remainingMs <= 0) throw new IOException(AppText.get(R.string.probe_02), failure);
                int timeoutMs = (int) Math.min(IO_TIMEOUT_MS, Math.max(1_000L, remainingMs));
                try {
                    return verifyEndpoint(socksPort, URI.create(url), timeoutMs);
                } catch (IOException error) {
                    failure = error;
                }
            }
            if (round + 1 < ROUNDS) {
                try {
                    Thread.sleep(ROUND_PAUSE_MS);
                } catch (InterruptedException interrupted) {
                    Thread.currentThread().interrupt();
                    throw new IOException(AppText.get(R.string.probe_01), interrupted);
                }
            }
        }
        throw new IOException(AppText.get(R.string.probe_02), failure);
    }

    static OutboundCheck verifyEndpoint(int socksPort, URI endpoint) throws IOException {
        return verifyEndpoint(socksPort, endpoint, IO_TIMEOUT_MS);
    }

    static OutboundCheck verifyEndpoint(int socksPort, URI endpoint, int timeoutMs) throws IOException {
        String host = endpoint.getHost();
        Proxy proxy = new Proxy(Proxy.Type.SOCKS, new InetSocketAddress("127.0.0.1", socksPort));
        long start = System.nanoTime();
        try (Socket socket = new Socket(proxy)) {
            socket.setSoTimeout(timeoutMs);
            // The SOCKS bridge forwards the hostname to SSH without local DNS.
            socket.connect(InetSocketAddress.createUnresolved(host, 443), timeoutMs);
            SSLSocketFactory factory = (SSLSocketFactory) SSLSocketFactory.getDefault();
            try (SSLSocket tls = (SSLSocket) factory.createSocket(socket, host, 443, true)) {
                SSLParameters parameters = tls.getSSLParameters();
                parameters.setEndpointIdentificationAlgorithm("HTTPS");
                tls.setSSLParameters(parameters);
                tls.setSoTimeout(timeoutMs);
                tls.startHandshake();
                String request = "GET " + endpoint.getRawPath() + " HTTP/1.1\r\nHost: " + host
                        + "\r\nConnection: close\r\n\r\n";
                tls.getOutputStream().write(request.getBytes(StandardCharsets.US_ASCII));
                tls.getOutputStream().flush();
                requireNoContent(new BufferedInputStream(tls.getInputStream()));
                long elapsed = TimeUnit.NANOSECONDS.toMillis(System.nanoTime() - start);
                return new OutboundCheck(Math.max(1L, elapsed), endpoint.toString());
            }
        }
    }

    private static void requireNoContent(BufferedInputStream input) throws IOException {
        StringBuilder status = new StringBuilder();
        for (int value; status.length() < 256 && (value = input.read()) != -1; ) {
            if (value == '\n') {
                if (status.toString().matches("HTTP/1\\.[01] 204(?: [^\\r]*)?\\r")) return;
                break;
            }
            status.append((char) value);
        }
        throw new IOException(AppText.get(R.string.probe_03));
    }
}
