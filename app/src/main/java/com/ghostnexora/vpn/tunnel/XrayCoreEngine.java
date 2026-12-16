package com.ghostnexora.vpn.tunnel;

import com.ghostnexora.vpn.util.AppText;
import com.ghostnexora.vpn.R;

import android.content.Context;
import android.provider.Settings;

import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.nio.file.AtomicMoveNotSupportedException;
import java.nio.file.Files;
import java.nio.file.StandardCopyOption;
import java.security.MessageDigest;
import java.util.Arrays;
import java.util.List;
import java.util.Base64;
import java.util.concurrent.atomic.AtomicBoolean;

import go.Seq;
import kotlin.Unit;
import kotlin.jvm.functions.Function1;
import libv2ray.CoreCallbackHandler;
import libv2ray.CoreController;
import libv2ray.Libv2ray;

/** Java adapter around the bundled AndroidLibXrayLite native core. */
public final class XrayCoreEngine {
    private static final AtomicBoolean INITIALIZED = new AtomicBoolean(false);
    private static final Object INITIALIZATION_LOCK = new Object();
    private static final List<String> REQUIRED_ASSETS = Arrays.asList("geoip.dat", "geosite.dat");
    static final List<String> CONNECTIVITY_TEST_URLS = Arrays.asList(
            "https://cp.cloudflare.com/generate_204",
            "https://www.gstatic.com/generate_204"
    );

    private final Context appContext;
    private final Function1<? super String, Unit> onStatus;
    private volatile CoreController controller;

    public XrayCoreEngine(Context context, Function1<? super String, Unit> onStatus) {
        if (context == null) throw new IllegalArgumentException("context == null");
        this.appContext = context.getApplicationContext();
        this.onStatus = onStatus != null ? onStatus : ignored -> Unit.INSTANCE;
    }

    public XrayCoreEngine(Context context) {
        this(context, ignored -> Unit.INSTANCE);
    }

    public synchronized boolean isRunning() {
        CoreController current = controller;
        return current != null && current.getIsRunning();
    }

    public synchronized OutboundCheck verifyOutbound(String config) {
        initializeCore();
        status("[CORE] " + AppText.get(R.string.xr_05));
        return measureAcrossEndpoints(url -> Libv2ray.measureOutboundDelay(config, url));
    }

    public OutboundCheck verifyActiveOutbound() throws Exception {
        // Slow carrier links can fail the first measureDelay even when the
        // tunnel works; try both endpoints, twice, before giving up.
        RuntimeException failure = null;
        for (int round = 0; round < 2; round++) {
            try {
                return measureAcrossEndpoints(endpoint -> {
                    try {
                        return verifyActiveOutbound(endpoint).getLatencyMs();
                    } catch (Exception error) {
                        throw new IllegalStateException(firstMessage(error, "measureDelay"), error);
                    }
                });
            } catch (RuntimeException error) {
                failure = error;
            }
        }
        throw failure;
    }

    OutboundCheck verifyActiveOutbound(String endpoint) throws Exception {
        CoreController current = controller;
        if (current == null || !current.getIsRunning()) {
            throw new IllegalStateException(AppText.get(R.string.xr_06));
        }
        // MeasureDelay dials through this instance's dispatcher. The proxy is
        // the first/default outbound, so neither the Android UID exclusion nor
        // a new core instance can send this request over the physical network directly.
        long latency = current.measureDelay(endpoint);
        if (latency < 0 || current != controller || !current.getIsRunning()) {
            throw new IllegalStateException(AppText.get(R.string.xr_07));
        }
        return new OutboundCheck(Math.max(1L, latency), endpoint);
    }

    public synchronized void start(String config, int tunFd) {
        if (tunFd <= 0) throw new IllegalArgumentException(AppText.get(R.string.xr_08));
        if (isRunning()) throw new IllegalStateException(AppText.get(R.string.xr_09));

        initializeCore();
        status("[CORE] " + AppText.get(R.string.xr_10));
        CoreController newController = Libv2ray.newCoreController(new CoreCallback());
        controller = newController;
        try {
            status("[TUN] " + AppText.get(R.string.xr_11));
            newController.startLoop(config, tunFd);
            if (!newController.getIsRunning()) throw new IllegalStateException(AppText.get(R.string.xr_12));
            status("[CORE] " + AppText.get(R.string.xr_13));
        } catch (Throwable error) {
            controller = null;
            try { newController.stopLoop(); } catch (Throwable ignored) { }
            throw new IllegalStateException(firstMessage(error, AppText.get(R.string.xr_14)), error);
        }
    }

    public synchronized XrayTrafficDelta drainProxyTraffic() {
        CoreController activeController = controller;
        if (activeController == null || !activeController.getIsRunning()) return new XrayTrafficDelta();
        try {
            return XrayTrafficDelta.fromOutboundStats(activeController.queryAllOutboundTrafficStats());
        } catch (RuntimeException ignored) {
            return new XrayTrafficDelta();
        }
    }

    public synchronized void stop() {
        CoreController activeController = controller;
        if (activeController == null) return;
        controller = null;
        try { if (activeController.getIsRunning()) activeController.stopLoop(); } catch (Throwable ignored) { }
    }

    public String version() {
        try { return Libv2ray.checkVersionX(); } catch (Throwable ignored) { return "desconocida"; }
    }

    private OutboundCheck measureAcrossEndpoints(EndpointMeasure measure) {
        Throwable lastError = null;
        for (int index = 0; index < CONNECTIVITY_TEST_URLS.size(); index++) {
            String endpoint = CONNECTIVITY_TEST_URLS.get(index);
            try {
                status("[NETWORK] " + AppText.get(R.string.xr_15, (index + 1), CONNECTIVITY_TEST_URLS.size()));
                long latency = measure.measure(endpoint);
                if (latency >= 0L) {
                    status("[NETWORK] " + AppText.get(R.string.xr_16, latency));
                    return new OutboundCheck(latency, endpoint);
                }
                lastError = new IllegalStateException(AppText.get(R.string.xr_17, latency));
            } catch (Throwable error) {
                lastError = error;
                status("[NETWORK] " + AppText.get(R.string.xr_18, (index + 1), truncate(firstMessage(error, error.getClass().getSimpleName()), 160)));
            }
        }
        String detail = truncate(firstMessage(lastError, ""), 180);
        throw new IllegalStateException(
                AppText.get(R.string.xr_19, (!detail.isEmpty() ? ": " + detail : "")),
                lastError
        );
    }

    private void initializeCore() {
        if (INITIALIZED.get()) return;
        synchronized (INITIALIZATION_LOCK) {
            if (INITIALIZED.get()) return;
            try {
                status("[CORE] " + AppText.get(R.string.xr_20));
                Seq.setContext(appContext);
                File assetsDir = new File(appContext.getFilesDir(), "xray-assets");
                if (!assetsDir.exists() && !assetsDir.mkdirs()) throw new IOException(AppText.get(R.string.xr_21));
                prepareEmbeddedGeoData(assetsDir);
                for (String name : REQUIRED_ASSETS) {
                    File asset = new File(assetsDir, name);
                    if (!asset.isFile() || asset.length() <= 0L) throw new IllegalStateException(AppText.get(R.string.xr_22, name));
                }
                status("[CORE] " + AppText.get(R.string.xr_23));
                Libv2ray.initCoreEnv(assetsDir.getAbsolutePath(), deviceKey());
                INITIALIZED.set(true);
                status("[CORE] " + AppText.get(R.string.xr_24));
            } catch (Throwable error) {
                INITIALIZED.set(false);
                if (error instanceof RuntimeException) throw (RuntimeException) error;
                throw new IllegalStateException(firstMessage(error, AppText.get(R.string.xr_25)), error);
            }
        }
    }

    private void prepareEmbeddedGeoData(File assetDirectory) throws IOException {
        for (String fileName : REQUIRED_ASSETS) {
            File destination = new File(assetDirectory, fileName);
            if (destination.isFile() && destination.length() > 0L) continue;
            File staged = File.createTempFile(fileName + "-", ".tmp", assetDirectory);
            try {
                try (java.io.InputStream input = appContext.getAssets().open(fileName);
                     FileOutputStream output = new FileOutputStream(staged)) {
                    byte[] buffer = new byte[16 * 1024];
                    int read;
                    while ((read = input.read(buffer)) >= 0) {
                        if (read > 0) output.write(buffer, 0, read);
                    }
                    output.flush();
                }
                if (staged.length() <= 0L) throw new IOException("Embedded " + fileName + " is empty");
                try {
                    Files.move(staged.toPath(), destination.toPath(), StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING);
                } catch (AtomicMoveNotSupportedException ignored) {
                    Files.move(staged.toPath(), destination.toPath(), StandardCopyOption.REPLACE_EXISTING);
                }
            } finally {
                if (staged.exists()) staged.delete();
            }
        }
    }

    private String deviceKey() throws Exception {
        String androidId = Settings.Secure.getString(appContext.getContentResolver(), Settings.Secure.ANDROID_ID);
        if (androidId == null || androidId.trim().isEmpty()) androidId = appContext.getPackageName();
        byte[] digest = MessageDigest.getInstance("SHA-256").digest(
                (appContext.getPackageName() + ':' + androidId).getBytes(java.nio.charset.StandardCharsets.UTF_8));
        try {
            // Xray decodes xray.xudp.basekey as unpadded Base64URL and requires 32 bytes.
            return Base64.getUrlEncoder().withoutPadding().encodeToString(digest);
        } finally {
            Arrays.fill(digest, (byte) 0);
        }
    }

    private void status(String message) { onStatus.invoke(message); }

    private static String firstMessage(Throwable error, String fallback) {
        Throwable current = error;
        while (current != null) {
            String message = current.getMessage();
            if (message != null && !message.trim().isEmpty()) return message.replace('\n', ' ').trim();
            current = current.getCause();
        }
        return fallback;
    }

    private static String truncate(String value, int max) {
        if (value == null) return "";
        String normalized = value.replace('\n', ' ').trim();
        return normalized.length() <= max ? normalized : normalized.substring(0, max);
    }

    @FunctionalInterface
    private interface EndpointMeasure {
        long measure(String url) throws Exception;
    }

    private final class CoreCallback implements CoreCallbackHandler {
        @Override public long startup() { status("[CORE] " + AppText.get(R.string.xr_26)); return 0L; }
        @Override public long shutdown() { status("[CORE] " + AppText.get(R.string.xr_27)); return 0L; }
        @Override public long onEmitStatus(long code, String message) {
            if (message != null && !message.trim().isEmpty()) status("[CORE] " + AppText.get(R.string.xr_28, code, message));
            return 0L;
        }
    }
}
