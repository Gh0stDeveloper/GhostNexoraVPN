package com.ghostnexora.vpn.tunnel;

import com.ghostnexora.vpn.util.AppText;
import com.ghostnexora.vpn.R;

import android.content.Context;

import com.ghostnexora.vpn.data.model.NaiveOptions;
import com.ghostnexora.vpn.data.model.VpnProfile;

import java.io.BufferedReader;
import java.io.File;
import java.io.IOException;
import java.io.InputStreamReader;
import java.net.InetSocketAddress;
import java.net.ServerSocket;
import java.net.Socket;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;

/**
 * naive run as an Android subprocess, exposing a local SOCKS inbound.
 * Used for NaiveProxy, which neither Xray-core nor the bundled sing-box
 * can speak. The Xray TUN routes to {@link #port} through the existing
 * SOCKS-bridge path, exactly like the sing-box process used for TUIC.
 *
 * Unlike sing-box, naive needs no configuration file: it takes
 * {@code --listen=socks://127.0.0.1:PORT} and
 * {@code --proxy=https://user:pass@host:port} on the command line.
 */
final class NaiveTunnelProcess implements AutoCloseable {
    private final Process process;
    final int port;

    private NaiveTunnelProcess(Process process, int port) {
        this.process = process;
        this.port = port;
    }

    static NaiveTunnelProcess start(Context context, VpnProfile profile) {
        int port = reserveLocalPort();
        List<String> command = new ArrayList<>();
        command.add(executable(context));
        try {
            command.addAll(NaiveOptions.args(profile, port));
        } catch (IllegalArgumentException error) {
            throw new IllegalStateException(AppText.get(R.string.naive_01), error);
        }

        Process process;
        try {
            process = new ProcessBuilder(command)
                    .redirectErrorStream(true)
                    .start();
        } catch (IOException error) {
            throw new IllegalStateException(AppText.get(R.string.naive_02), error);
        }

        Thread drain = new Thread(() -> drain(process), "naive-output");
        drain.setDaemon(true);
        drain.start();

        if (!awaitPort(process, port, 10_000L)) {
            process.destroyForcibly();
            throw new IllegalStateException(AppText.get(R.string.naive_03));
        }
        return new NaiveTunnelProcess(process, port);
    }

    /** Binds an ephemeral loopback port, then releases it for naive to claim. */
    private static int reserveLocalPort() {
        try (ServerSocket socket = new ServerSocket()) {
            socket.setReuseAddress(true);
            socket.bind(new InetSocketAddress("127.0.0.1", 0));
            return socket.getLocalPort();
        } catch (IOException error) {
            throw new IllegalStateException(AppText.get(R.string.naive_02), error);
        }
    }

    private static boolean awaitPort(Process process, int port, long timeoutMillis) {
        long deadline = System.currentTimeMillis() + timeoutMillis;
        while (System.currentTimeMillis() < deadline) {
            if (!process.isAlive()) return false;
            try (Socket probe = new Socket()) {
                probe.connect(new InetSocketAddress("127.0.0.1", port), 400);
                return true;
            } catch (IOException retry) {
                try {
                    Thread.sleep(150L);
                } catch (InterruptedException interrupted) {
                    Thread.currentThread().interrupt();
                    return false;
                }
            }
        }
        return false;
    }

    private static void drain(Process process) {
        try (BufferedReader reader = new BufferedReader(
                new InputStreamReader(process.getInputStream(), StandardCharsets.UTF_8))) {
            while (reader.readLine() != null) {
                // naive logs may carry server identifiers; discard them.
            }
        } catch (IOException ignored) {
        }
    }

    private static String executable(Context context) {
        return new File(context.getApplicationInfo().nativeLibraryDir, "libgnxnaive.so").getAbsolutePath();
    }

    boolean isAlive() {
        return process.isAlive();
    }

    @Override
    public void close() {
        process.destroyForcibly();
    }
}
