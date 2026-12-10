package com.ghostnexora.vpn.tunnel;

import com.ghostnexora.vpn.util.AppText;
import com.ghostnexora.vpn.R;

import android.content.Context;

import com.ghostnexora.vpn.data.model.VpnProfile;

import java.io.BufferedReader;
import java.io.File;
import java.io.IOException;
import java.io.InputStreamReader;
import java.net.InetSocketAddress;
import java.net.ServerSocket;
import java.net.Socket;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;

/**
 * sing-box run as an Android subprocess, exposing a local SOCKS/HTTP (mixed)
 * inbound. Used for TUIC, ShadowTLS, Juicity and Snell, which Xray-core
 * cannot speak (ShadowTLS) or which are served by sing-box by design. The
 * Xray TUN routes to {@link #port} through the existing SOCKS-bridge path.
 */
final class SingboxTunnelProcess implements AutoCloseable {
    private final Process process;
    private final File workDir;
    final int port;

    private SingboxTunnelProcess(Process process, File workDir, int port) {
        this.process = process;
        this.workDir = workDir;
        this.port = port;
    }

    static SingboxTunnelProcess start(Context context, VpnProfile profile) {
        int port = reserveLocalPort();
        File workDir = new File(context.getFilesDir(), "singbox");
        if (!workDir.exists() && !workDir.mkdirs()) {
            throw new IllegalStateException(AppText.get(R.string.singbox_01));
        }
        File config = new File(workDir, "singbox-config.json");
        try {
            String json;
            switch (profile.getSelectedMode()) {
                case SHADOWTLS:
                    json = SingboxConfigFactory.INSTANCE.buildShadowTls(profile, port);
                    break;
                case JUICITY:
                    json = SingboxConfigFactory.INSTANCE.buildJuicity(profile, port);
                    break;
                case SNELL:
                    json = SingboxConfigFactory.INSTANCE.buildSnell(profile, port);
                    break;
                default:
                    json = SingboxConfigFactory.INSTANCE.buildTuic(profile, port);
                    break;
            }
            Files.write(config.toPath(), json.getBytes(StandardCharsets.UTF_8));
        } catch (IOException error) {
            throw new IllegalStateException(AppText.get(R.string.singbox_01), error);
        }

        Process process;
        try {
            process = new ProcessBuilder(
                    executable(context), "run", "-D", workDir.getAbsolutePath(),
                    "-c", config.getAbsolutePath())
                    .redirectErrorStream(true)
                    .start();
        } catch (IOException error) {
            throw new IllegalStateException(AppText.get(R.string.singbox_02), error);
        }

        Thread drain = new Thread(() -> drain(process), "singbox-output");
        drain.setDaemon(true);
        drain.start();

        if (!awaitPort(process, port, 10_000L)) {
            process.destroyForcibly();
            throw new IllegalStateException(AppText.get(R.string.singbox_03));
        }
        return new SingboxTunnelProcess(process, workDir, port);
    }

    /** Binds an ephemeral loopback port, then releases it for sing-box to claim. */
    private static int reserveLocalPort() {
        try (ServerSocket socket = new ServerSocket()) {
            socket.setReuseAddress(true);
            socket.bind(new InetSocketAddress("127.0.0.1", 0));
            return socket.getLocalPort();
        } catch (IOException error) {
            throw new IllegalStateException(AppText.get(R.string.singbox_02), error);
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
                // sing-box logs may carry server identifiers; discard them.
            }
        } catch (IOException ignored) {
        }
    }

    private static String executable(Context context) {
        return new File(context.getApplicationInfo().nativeLibraryDir, "libgnxsingbox.so").getAbsolutePath();
    }

    boolean isAlive() {
        return process.isAlive();
    }

    @Override
    public void close() {
        process.destroyForcibly();
        File config = new File(workDir, "singbox-config.json");
        if (config.exists()) {
            //noinspection ResultOfMethodCallIgnored
            config.delete();
        }
    }
}
