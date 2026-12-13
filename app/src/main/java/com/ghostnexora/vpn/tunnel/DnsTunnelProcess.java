package com.ghostnexora.vpn.tunnel;

import com.ghostnexora.vpn.util.AppText;
import com.ghostnexora.vpn.R;
import com.ghostnexora.vpn.data.model.SlowDnsEngine;

import android.content.Context;

import java.io.BufferedReader;
import java.io.File;
import java.io.IOException;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;

final class DnsTunnelProcess implements AutoCloseable {
    private static final String READY = "GNX_DNSTT_PORT=";

    private final Process process;
    final int port;

    private DnsTunnelProcess(Process process, int port) {
        this.process = process;
        this.port = port;
    }

    static DnsTunnelProcess start(Context context, DnsTunnelProfile profile) {
        return start(context, profile, 0);
    }

    /**
     * @param preferredLocalPort loopback port the DNS client listens on;
     *                           0 reserves an ephemeral port instead.
     */
    static DnsTunnelProcess start(Context context, DnsTunnelProfile profile, int preferredLocalPort) {
        // The bundled dnstt binary only implements the classic engine and has
        // no flag for the hardening options (its client only takes -udp/-dot/
        // -doh, -pubkey and -utls). Refuse instead of silently ignoring them:
        // the profile editor validation already blocks these combinations,
        // this is defence in depth for every other caller.
        if (profile.getEngine() != SlowDnsEngine.CLASSIC) {
            throw new IllegalStateException(AppText.get(R.string.slowdns_err_engine));
        }
        if (profile.getAuthoritative() || profile.getNoise() || profile.getStealth() || profile.getBoost()) {
            throw new IllegalStateException(AppText.get(R.string.slowdns_err_hardening));
        }
        String localBind = "127.0.0.1:" + (preferredLocalPort > 0 ? preferredLocalPort : 0);
        Process process;
        try {
            process = new ProcessBuilder(executable(context), "-" + profile.getTransport(),
                    profile.getResolver(), "-pubkey", profile.getPublicKey(), "-utls", "none",
                    profile.getDomain(), localBind)
                    .redirectErrorStream(true).start();
        } catch (IOException error) {
            throw new IllegalStateException(AppText.get(R.string.dnsp_01), error);
        }

        CompletableFuture<Integer> localPort = new CompletableFuture<>();
        Thread reader = new Thread(() -> readPort(process, localPort), "dnstt-output");
        reader.setDaemon(true);
        reader.start();

        try {
            return new DnsTunnelProcess(process, localPort.get(8, TimeUnit.SECONDS));
        } catch (InterruptedException error) {
            Thread.currentThread().interrupt();
        } catch (ExecutionException | TimeoutException ignored) {
            // Engine details may contain private configuration identifiers.
        }
        process.destroyForcibly();
        throw new IllegalStateException(AppText.get(R.string.dnsp_02));
    }

    private static void readPort(Process process, CompletableFuture<Integer> localPort) {
        try (BufferedReader lines = new BufferedReader(new InputStreamReader(
                process.getInputStream(), StandardCharsets.UTF_8))) {
            String line;
            while ((line = lines.readLine()) != null) {
                if (line.startsWith(READY)) {
                    int port = Integer.parseInt(line.substring(READY.length()));
                    if (port > 0 && port <= 65535) localPort.complete(port);
                }
            }
        } catch (IOException | NumberFormatException ignored) {
        } finally {
            localPort.completeExceptionally(new IOException(AppText.get(R.string.dnsp_03)));
        }
    }

    static boolean probeUdp(Context context, DnsTunnelProfile profile) {
        Process probe = null;
        try {
            probe = new ProcessBuilder(executable(context), "--resolver-check",
                    profile.getResolver(), profile.getDomain())
                    .redirectOutput(new File("/dev/null"))
                    .redirectError(new File("/dev/null"))
                    .start();
            return probe.waitFor(3, TimeUnit.SECONDS) && probe.exitValue() == 0;
        } catch (IOException ignored) {
            return false;
        } catch (InterruptedException error) {
            Thread.currentThread().interrupt();
            return false;
        } finally {
            if (probe != null && probe.isAlive()) probe.destroyForcibly();
        }
    }

    private static String executable(Context context) {
        return new File(context.getApplicationInfo().nativeLibraryDir, "libgnxdnstt.so").getAbsolutePath();
    }

    boolean isAlive() { return process.isAlive(); }

    @Override
    public void close() { process.destroyForcibly(); }
}
