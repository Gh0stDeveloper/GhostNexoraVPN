package com.ghostnexora.vpn.service;

import com.ghostnexora.vpn.util.AppText;

import android.app.PendingIntent;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.net.ConnectivityManager;
import android.net.LinkAddress;
import android.net.LinkProperties;
import android.net.Network;
import android.net.NetworkCapabilities;
import android.net.NetworkRequest;
import android.net.RouteInfo;
import android.net.VpnService;
import android.os.Binder;
import android.os.Build;
import android.os.Handler;
import android.os.IBinder;
import android.os.Looper;
import android.os.ParcelFileDescriptor;
import android.os.Process;
import android.os.SystemClock;
import android.provider.Settings;

import androidx.annotation.Nullable;
import androidx.core.content.ContextCompat;

import com.ghostnexora.vpn.util.PhysicalNetworkLabel;
import com.ghostnexora.vpn.BuildConfig;
import com.ghostnexora.vpn.GhostNexoraApp;
import com.ghostnexora.vpn.R;
import com.ghostnexora.vpn.security.TrustedClock;
import com.ghostnexora.vpn.core.VpnRuntimeStateStore;
import com.ghostnexora.vpn.data.model.AppRoutingMode;
import com.ghostnexora.vpn.data.model.AppRoutingPreferences;
import com.ghostnexora.vpn.data.model.ConnectionMode;
import com.ghostnexora.vpn.data.model.LogLevel;
import com.ghostnexora.vpn.data.model.NetworkPreferences;
import com.ghostnexora.vpn.data.model.VpnConnectionState;
import com.ghostnexora.vpn.data.model.VpnProfile;
import com.ghostnexora.vpn.data.model.VpnTrafficStats;
import com.ghostnexora.vpn.data.repository.ProfileRepository;
import com.ghostnexora.vpn.data.repository.VpnRepositoryBridge;
import com.ghostnexora.vpn.tunnel.OutboundCheck;
import com.ghostnexora.vpn.tunnel.OutboundSocketProtection;
import com.ghostnexora.vpn.tunnel.TunnelLogEvent;
import com.ghostnexora.vpn.tunnel.TunnelLogEventParser;
import com.ghostnexora.vpn.tunnel.TunnelManager;
import com.ghostnexora.vpn.tunnel.TunnelRuntime;
import com.ghostnexora.vpn.tunnel.XrayTrafficDelta;
import com.ghostnexora.vpn.ui.MainActivity;

import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;

import javax.inject.Inject;

import dagger.hilt.android.AndroidEntryPoint;
import kotlin.Unit;
import kotlinx.coroutines.flow.StateFlow;

/**
 * Android VPN service implemented in Java.
 *
 * This class owns the VPN lifecycle and all Android data-plane primitives:
 * VpnService.Builder, TUN descriptor, underlying physical network selection,
 * VpnService.protect(Socket), transport start/stop, recovery and health work.
 * Kotlin remains in UI/models/persistence, but no Kotlin Service owns the VPN.
 */
@AndroidEntryPoint
public final class GhostVpnService extends VpnService {
    public static final String ACTION_CONNECT = "com.ghostnexora.vpn.CONNECT";
    public static final String ACTION_DISCONNECT = "com.ghostnexora.vpn.DISCONNECT";
    public static final String EXTRA_PROFILE_ID = "extra_profile_id";
    public static final String EXTRA_DISCONNECT_SOURCE = "extra_disconnect_source";

    private static final long VPN_REGISTRATION_TIMEOUT_MS = 5_000L;
    private static final long DATA_PLANE_VERIFICATION_TIMEOUT_MS = 15_000L;
    private static final long[] RECONNECT_DELAYS = {1_000L, 2_000L, 5_000L, 10_000L, 30_000L};

    public static final StateFlow<VpnConnectionState> connectionState =
            VpnRuntimeStateStore.getConnectionState();
    public static final StateFlow<VpnTrafficStats> trafficStats =
            VpnRuntimeStateStore.getTrafficStats();

    @Inject
    public ProfileRepository repository;

    private final IBinder runtimeLifetime = new Binder();
    private final Handler mainHandler = new Handler(Looper.getMainLooper());
    private final ExecutorService serviceExecutor = Executors.newSingleThreadExecutor(runnable -> {
        Thread thread = new Thread(runnable, "ghost-vpn-service");
        thread.setDaemon(false);
        return thread;
    });
    private final ScheduledExecutorService scheduler = Executors.newScheduledThreadPool(2, runnable -> {
        Thread thread = new Thread(runnable, "ghost-vpn-monitor");
        thread.setDaemon(true);
        return thread;
    });
    /* Native core callbacks run inline before startLoop() returns; persistence must not run there. */
    private final ExecutorService logExecutor = Executors.newSingleThreadExecutor(runnable -> {
        Thread thread = new Thread(runnable, "ghost-vpn-log-writer");
        thread.setDaemon(true);
        return thread;
    });
    private final AtomicBoolean reconnecting = new AtomicBoolean(false);
    private final Object tunnelLock = new Object();

    // Written and read on the serialized service executor.
    private int commandStartId;
    private VpnRepositoryBridge repositoryBridge;
    private ConnectivityManager connectivityManager;
    private TunnelManager tunnelManager;
    private ParcelFileDescriptor tunInterface;
    private TunnelRuntime tunnelRuntime;
    private VpnProfile activeProfile;
    private NetworkPreferences activeNetworkPreferences;
    private volatile Network underlyingNetwork;
    private volatile Network activeVpnNetwork;
    private volatile boolean physicalNetworkAvailable;
    private volatile String physicalNetworkType = AppText.get(R.string.net_none);
    private volatile boolean intentionalDisconnect;
    private volatile boolean destroyed;
    private volatile long sessionConnectedSince;
    private volatile long sessionReceivedBytes;
    private volatile long sessionSentBytes;
    private volatile long verifiedLatencyMs;
    private volatile int reconnectCount;
    private volatile int reconnectFailureCount;
    private volatile long dataPlaneVerificationGeneration;

    private volatile Future<?> dataPlaneVerificationTask;
    private volatile Future<?> dataPlaneTimeoutTask;
    private Future<?> healthTask;
    private Future<?> statsTask;
    private volatile Future<?> reconnectTask;

    private final BroadcastReceiver runtimeQueryReceiver = new BroadcastReceiver() {
        @Override
        public void onReceive(Context context, Intent intent) {
            if (VpnServiceContract.ACTION_QUERY_RUNTIME.equals(intent.getAction())) {
                submit(GhostVpnService.this::broadcastCurrentRuntime);
            }
        }
    };

    private final ConnectivityManager.NetworkCallback networkCallback =
            new ConnectivityManager.NetworkCallback() {
                @Override
                public void onAvailable(Network network) {
                    submit(() -> {
                        Network preferred = findUsablePhysicalNetwork(null);
                        if (preferred == null) return;
                        registerUnderlyingNetwork(preferred);
                        log(LogLevel.INFO, AppText.get(R.string.svc_physical_available, physicalNetworkType),
                                profileId(), "NETWORK");
                        if (VpnRuntimeStateStore.currentConnectionState()
                                instanceof VpnConnectionState.Reconnecting) {
                            triggerReconnect(AppText.get(R.string.svc_physical_back));
                        }
                    });
                }

                @Override
                public void onCapabilitiesChanged(Network network, NetworkCapabilities capabilities) {
                    if (network.equals(underlyingNetwork)
                            && capabilities.hasCapability(NetworkCapabilities.NET_CAPABILITY_NOT_VPN)) {
                        physicalNetworkAvailable =
                                capabilities.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET);
                        physicalNetworkType = PhysicalNetworkLabel.from(GhostVpnService.this, capabilities);
                    }
                }

                @Override
                public void onLost(Network network) {
                    submit(() -> handlePhysicalNetworkLost(network));
                }
            };

    public static void updateState(VpnConnectionState state) {
        VpnRuntimeStateStore.publishConnectionState(state);
    }

    @Override
    public void onCreate() {
        super.onCreate();
        repositoryBridge = new VpnRepositoryBridge(repository);
        connectivityManager =
                (ConnectivityManager) getSystemService(Context.CONNECTIVITY_SERVICE);
        tunnelManager = new TunnelManager(getApplicationContext(), status -> {
            TunnelLogEvent event = TunnelLogEventParser.INSTANCE.parse(status);
            if (event != null) {
                log(event.getLevel(), status, profileId(), event.getTag());
            }
            return Unit.INSTANCE;
        });
        OutboundSocketProtection.install(this::protect);
        OutboundSocketProtection.installDatagram(this::protect);

        Network initial = findUsablePhysicalNetwork(null);
        if (initial != null) {
            registerUnderlyingNetwork(initial);
        }
        registerPhysicalNetworkCallback();
        ContextCompat.registerReceiver(
                this,
                runtimeQueryReceiver,
                new IntentFilter(VpnServiceContract.ACTION_QUERY_RUNTIME),
                ContextCompat.RECEIVER_NOT_EXPORTED
        );
    }

    @Nullable
    @Override
    public IBinder onBind(Intent intent) {
        return super.onBind(intent);
    }

    @Override
    public int onStartCommand(@Nullable Intent intent, int flags, int startId) {
        String action = intent != null ? intent.getAction() : null;
        if (ACTION_CONNECT.equals(action)) {
            startPreparingForeground(AppText.get(R.string.svc_preparing));
            String profileId = intent.getStringExtra(EXTRA_PROFILE_ID);
            submit(() -> {
                commandStartId = startId;
                if (profileId == null || profileId.trim().isEmpty()) {
                    publishState(new VpnConnectionState.Error(AppText.get(R.string.svc_no_profile), ""));
                    log(LogLevel.ERROR, AppText.get(R.string.svc_no_profile_log), null, "VPN");
                    stopAfterCommand();
                    return;
                }
                handleConnect(profileId);
            });
        } else if (ACTION_DISCONNECT.equals(action)) {
            String source = intent.getStringExtra(EXTRA_DISCONNECT_SOURCE);
            cancelTask(reconnectTask);
            submit(() -> {
                commandStartId = startId;
                log(LogLevel.INFO, AppText.get(R.string.svc_disconnect_order,
                source != null ? source : AppText.get(R.string.svc_unknown_source)), profileId(), "VPN");
                handleDisconnect();
            });
        } else {
            stopSelfResult(startId);
        }
        return START_NOT_STICKY;
    }

    @Override
    public void onRevoke() {
        cancelTask(reconnectTask);
        submit(() -> {
            log(LogLevel.WARNING, AppText.get(R.string.svc_revoked), profileId(), "VPN");
            handleDisconnect();
        });
    }

    @Override
    public void onDestroy() {
        destroyed = true;
        boolean requestedStop = intentionalDisconnect;
        mainHandler.removeCallbacksAndMessages(null);
        unregisterReceiver(runtimeQueryReceiver);
        intentionalDisconnect = true;
        cancelTask(reconnectTask);
        cancelDataPlaneVerification();
        cancelTask(healthTask);
        cancelTask(statsTask);
        serviceExecutor.shutdownNow();
        cleanupTunnel();
        stopService(new Intent(this, FloatingWindowService.class));
        VpnConnectionState previousState = VpnRuntimeStateStore.currentConnectionState();
        if (!(previousState instanceof VpnConnectionState.Disconnected)
                && !(previousState instanceof VpnConnectionState.Error)) {
            publishTraffic(emptyTraffic());
            if (requestedStop || previousState instanceof VpnConnectionState.Disconnecting) {
                publishState(VpnConnectionState.Disconnected.INSTANCE);
            } else {
                String message = AppText.get(R.string.svc_engine_exit);
                publishState(new VpnConnectionState.Error(message, ""));
                log(LogLevel.ERROR, message, profileId(), "VPN");
            }
        }
        OutboundSocketProtection.clear();
        try {
            connectivityManager.unregisterNetworkCallback(networkCallback);
        } catch (Throwable ignored) {
        }
        try {
            setUnderlyingNetworks(null);
        } catch (Throwable ignored) {
        }
        scheduler.shutdownNow();
        logExecutor.shutdown();
        super.onDestroy();
    }

    private void handleConnect(String profileId) {
        VpnProfile profile;
        try {
            profile = repositoryBridge.getProfileForConnection(profileId);
        } catch (Throwable error) {
            failStartup(profileId, null, safeMessage(error, AppText.get(R.string.svc_protected_open_failed)));
            return;
        }
        if (profile == null) {
            failStartup(profileId, null, AppText.get(R.string.svc_profile_not_found));
            return;
        }

        intentionalDisconnect = false;
        cancelTask(reconnectTask);
        cancelDataPlaneVerification();
        cancelTask(healthTask);
        cancelTask(statsTask);
        cleanupTunnel();
        activeProfile = profile;
        reconnectCount = 0;
        reconnectFailureCount = 0;
        verifiedLatencyMs = 0L;
        sessionConnectedSince = 0L;
        publishState(new VpnConnectionState.Connecting(profile.getName()));
        startForeground(
                GhostNexoraApp.NOTIF_ID_VPN,
                VpnNotificationHelper.build(this,
                        new VpnConnectionState.Connecting(profile.getName()))
        );

        try {
            validateProfile(profile);
            requireNotExpired(profile);
            ensurePhysicalNetwork();
            NetworkPreferences preferences = repositoryBridge.networkPreferences();
            AppRoutingPreferences appRouting = repositoryBridge.appRoutingPreferences();
            if (!appRouting.isValid()) {
                throw new IllegalStateException(
                        "App-routing invalid: select at least one selected application [APP-ROUTE-001]"
                );
            }
            activeNetworkPreferences = preferences;
            log(LogLevel.INFO,
                    "Red VPN: " + preferences.getIpMode().getLabel() + " · MTU " +
                            preferences.getValidatedMtu() + " · " + (preferences.getVpnDnsEnabled() ? preferences.getDnsMode().getLabel() : AppText.get(R.string.svc_system_dns)),
                    profile.getId(), "SETTINGS");
            log(LogLevel.INFO, "Iniciando " + profile.getConnectionModeLabel(), profile.getId(), "VPN");
            logConnectionSnapshot(profile);

            ParcelFileDescriptor tun;
            synchronized (tunnelLock) {
                if (destroyed) return;
                tun = buildTunInterface(profile, preferences, appRouting);
                if (tun == null) {
                    throw new IllegalStateException(AppText.get(R.string.svc_err_tun_failed));
                }
                tunInterface = tun;
            }
            Network network = underlyingNetwork;
            if (network != null) {
                try {
                    setUnderlyingNetworks(new Network[]{network});
                } catch (Throwable ignored) {
                }
            }
            log(LogLevel.INFO,
                    "TUN activo · MTU " + preferences.getValidatedMtu() + " · " +
                            preferences.getIpMode().getLabel() + " · bypass propio aplicado",
                    profile.getId(), "NETWORK");

            synchronized (tunnelLock) {
                if (destroyed) return;
                tunnelRuntime = tunnelManager.start(profile, tun.getFd(), preferences);
            }
            activeVpnNetwork = awaitAndroidVpnRegistration(profile);
            if (!tunnelManager.isAlive(tunnelRuntime)) {
                throw new IllegalStateException(AppText.get(R.string.svc_err_closed_before_vpn));
            }
            beginDataPlaneVerification(profile, tunnelRuntime, false, 0);
        } catch (Throwable error) {
            cleanupTunnel();
            if (destroyed) return;
            String message = friendlyConnectionError(error, profile);
            activeProfile = null;
            VpnConnectionState.Error state =
                    new VpnConnectionState.Error(message, profile.getName(), errorCode(error, profile));
            publishState(state);
            VpnNotificationHelper.update(this, state);
            log(LogLevel.ERROR, message, profile.getId(), "VPN");
            stopAfterCommand();
        }
    }

    private void handleDisconnect() {
        intentionalDisconnect = true;
        cancelTask(reconnectTask);
        reconnecting.set(false);
        cancelDataPlaneVerification();
        cancelTask(healthTask);
        cancelTask(statsTask);
        String profileId = profileId();

        publishState(VpnConnectionState.Disconnecting.INSTANCE);
        VpnNotificationHelper.update(this, VpnConnectionState.Disconnecting.INSTANCE);
        log(LogLevel.INFO, AppText.get(R.string.svc_closing), profileId, "VPN");

        cleanupTunnel();
        stopService(new Intent(this, FloatingWindowService.class));
        activeProfile = null;
        sessionConnectedSince = 0L;
        publishTraffic(emptyTraffic());
        publishState(VpnConnectionState.Disconnected.INSTANCE);
        log(LogLevel.SUCCESS, "VPN desconectada", profileId, "VPN");
        stopAfterCommand();
    }

    private void triggerReconnect(String reason) {
        if (intentionalDisconnect || activeProfile == null || tunInterface == null || destroyed) {
            return;
        }
        if (!reconnecting.compareAndSet(false, true)) {
            return;
        }
        reconnectTask = serviceExecutor.submit(() -> {
            try {
                reconnectLoop(reason);
            } finally {
                reconnecting.set(false);
            }
        });
    }

    private void reconnectLoop(String reason) {
        VpnProfile profile = activeProfile;
        if (profile == null) {
            return;
        }
        cancelDataPlaneVerification();
        cancelTask(healthTask);
        synchronized (tunnelLock) {
            tunnelManager.stop(tunnelRuntime);
            tunnelRuntime = null;
        }

        boolean autoReconnect = repositoryBridge.autoReconnect();
        boolean killSwitch = repositoryBridge.killSwitch();
        if (!autoReconnect) {
            if (killSwitch) {
                String message = AppText.get(R.string.svc_lost_killswitch);
                VpnConnectionState.Error state = new VpnConnectionState.Error(message, profile.getName());
                publishState(state);
                VpnNotificationHelper.update(this, state);
                log(LogLevel.WARNING, reason + " · " + message, profile.getId(), "NETWORK");
            } else {
                cleanupTunnel();
                publishState(new VpnConnectionState.Error(AppText.get(R.string.svc_lost), profile.getName()));
                stopAfterCommand();
            }
            return;
        }

        // The current TUN retains the DNS servers and routes from initial setup.
        NetworkPreferences preferences = activeNetworkPreferences != null
                ? activeNetworkPreferences : repositoryBridge.networkPreferences();
        int maxAttempts = preferences.getValidatedReconnectAttempts();
        log(LogLevel.WARNING, AppText.get(R.string.svc_reconnect_start, reason, maxAttempts),
                profile.getId(), "NETWORK");

        while (!Thread.currentThread().isInterrupted() && !destroyed
                && !intentionalDisconnect && tunInterface != null
                && reconnectFailureCount < maxAttempts) {
            int attemptNumber = reconnectFailureCount + 1;
            int delayIndex = Math.max(0, attemptNumber - 1);
            long baseDelay = RECONNECT_DELAYS[Math.min(delayIndex, RECONNECT_DELAYS.length - 1)];
            long waitMs = baseDelay + ((delayIndex * 173L) % 650L);
            VpnConnectionState.Reconnecting state =
                    new VpnConnectionState.Reconnecting(profile.getName(), attemptNumber, waitMs);
            publishState(state);
            VpnNotificationHelper.update(this, state);

            if (!physicalNetworkAvailable) {
                Network replacement = findUsablePhysicalNetwork(null);
                if (replacement != null) {
                    registerUnderlyingNetwork(replacement);
                }
                if (!physicalNetworkAvailable) {
                    log(LogLevel.WARNING,
                            AppText.get(R.string.svc_waiting_network, attemptNumber),
                            profile.getId(), "NETWORK");
                    return;
                }
            }

            sleep(waitMs);
            if (Thread.currentThread().isInterrupted() || destroyed
                    || intentionalDisconnect || tunInterface == null) {
                return;
            }

            try {
                synchronized (tunnelLock) {
                    if (destroyed || Thread.currentThread().isInterrupted()) return;
                    tunnelManager.stop(tunnelRuntime);
                    tunnelRuntime = null;
                    if (tunInterface == null) {
                        throw new IllegalStateException(AppText.get(R.string.svc_tun_unavailable));
                    }
                    tunnelRuntime = tunnelManager.start(profile, tunInterface.getFd(), preferences);
                }
                activeVpnNetwork = awaitAndroidVpnRegistration(profile);
                if (tunnelManager.isAlive(tunnelRuntime)) {
                    beginDataPlaneVerification(profile, tunnelRuntime, true, attemptNumber);
                    return;
                }
                throw new IllegalStateException(
                        AppText.get(R.string.svc_closed_before_validation)
                );
            } catch (Throwable error) {
                reconnectFailureCount = attemptNumber;
                log(LogLevel.WARNING,
                        "Intento " + attemptNumber + "/" + maxAttempts + " · " +
                                safeMessage(error, "falló"),
                        profile.getId(), "NETWORK");
            }
        }

        if (!Thread.currentThread().isInterrupted() && !destroyed
                && !intentionalDisconnect && tunInterface != null) {
            finishReconnectExhausted(profile, maxAttempts, killSwitch);
        }
    }

    private void finishReconnectExhausted(
            VpnProfile profile,
            int maxAttempts,
            boolean killSwitch
    ) {
        cancelDataPlaneVerification();
        cancelTask(healthTask);
        cancelTask(statsTask);
        boolean noPhysicalNetwork = findUsablePhysicalNetwork(null) == null;
        String userMessage = noPhysicalNetwork
                ? AppText.get(R.string.svc_no_internet_title) + " · " + AppText.get(R.string.svc_no_internet_fix)
                : AppText.get(R.string.svc_connection_error_title) + " · " + AppText.get(R.string.svc_connection_error_fix);
        String logMessage = userMessage + " [RECONNECT-408] (" + maxAttempts + ")";
        if (killSwitch) {
            VpnConnectionState.Error state = new VpnConnectionState.Error(userMessage, profile.getName());
            publishState(state);
            VpnNotificationHelper.update(this, state);
            log(LogLevel.ERROR, logMessage + " · " + AppText.get(R.string.svc_kill_switch_blocked), profile.getId(), "NETWORK");
        } else {
            cleanupTunnel();
            activeProfile = null;
            sessionConnectedSince = 0L;
            publishTraffic(emptyTraffic());
            publishState(new VpnConnectionState.Error(userMessage, profile.getName()));
            log(LogLevel.ERROR, logMessage, profile.getId(), "NETWORK");
            stopAfterCommand();
        }
    }

    /**
     * Keeps the UI in verification until the active transport proves
     * bidirectional Internet access. The check reuses the existing core,
     * SOCKS bridge and SSH session; it never establishes a second VPN or SSH
     * login. Completion is posted back to the serialized service executor.
     */
    private void beginDataPlaneVerification(
            VpnProfile profile,
            TunnelRuntime expectedRuntime,
            boolean afterReconnect,
            int reconnectAttempt
    ) {
        cancelDataPlaneVerification();
        long generation = ++dataPlaneVerificationGeneration;
        if (activeVpnNetwork == null) {
            failDataPlaneVerification(
                    profile,
                    expectedRuntime,
                    generation,
                    afterReconnect,
                    reconnectAttempt,
                    new IllegalStateException(AppText.get(R.string.svc_vpn_network_unavailable))
            );
            return;
        }

        dataPlaneTimeoutTask = scheduler.schedule(
                () -> submit(() -> failDataPlaneVerification(
                        profile,
                        expectedRuntime,
                        generation,
                        afterReconnect,
                        reconnectAttempt,
                        new IllegalStateException(
                                AppText.get(R.string.svc_validation_timeout, DATA_PLANE_VERIFICATION_TIMEOUT_MS / 1_000L)
                        )
                )),
                DATA_PLANE_VERIFICATION_TIMEOUT_MS,
                TimeUnit.MILLISECONDS
        );
        dataPlaneVerificationTask = scheduler.submit(() -> {
            try {
                OutboundCheck check = tunnelManager.verifyActiveDataPlane(expectedRuntime);
                submit(() -> completeDataPlaneVerification(
                        profile,
                        expectedRuntime,
                        generation,
                        afterReconnect,
                        reconnectAttempt,
                        check
                ));
            } catch (Throwable error) {
                submit(() -> failDataPlaneVerification(
                        profile,
                        expectedRuntime,
                        generation,
                        afterReconnect,
                        reconnectAttempt,
                        error
                ));
            }
        });
    }

    private void completeDataPlaneVerification(
            VpnProfile profile,
            TunnelRuntime expectedRuntime,
            long generation,
            boolean afterReconnect,
            int reconnectAttempt,
            OutboundCheck check
    ) {
        if (!isCurrentDataPlaneVerification(profile, expectedRuntime, generation)) {
            return;
        }
        Network vpn = activeVpnNetwork;
        ParcelFileDescriptor tun = tunInterface;
        if (tun == null || !tun.getFileDescriptor().valid() || vpn == null || !isExpectedOwnedVpnNetwork(vpn)) {
            failDataPlaneVerification(
                    profile,
                    expectedRuntime,
                    generation,
                    afterReconnect,
                    reconnectAttempt,
                    new IllegalStateException(
                            AppText.get(R.string.svc_vpn_withdrawn)
                    )
            );
            return;
        }
        if (!tunnelManager.isAlive(expectedRuntime)) {
            failDataPlaneVerification(
                    profile,
                    expectedRuntime,
                    generation,
                    afterReconnect,
                    reconnectAttempt,
                    new IllegalStateException(
                            AppText.get(R.string.svc_closed_during_validation)
                    )
            );
            return;
        }
        if (!claimDataPlaneVerification(profile, expectedRuntime, generation)) {
            return;
        }

        verifiedLatencyMs = Math.max(0L, check.getLatencyMs());
        reconnectFailureCount = 0;
        if (afterReconnect) {
            reconnectCount++;
        }
        sessionConnectedSince = System.currentTimeMillis();
        VpnConnectionState.Connected connected = connectedState(profile);
        publishState(connected);
        VpnNotificationHelper.update(this, connected);
        log(LogLevel.SUCCESS,
                afterReconnect
                        ? AppText.get(R.string.svc_route_restored, reconnectAttempt)
                        : AppText.get(R.string.svc_route_confirmed),
                profile.getId(), "VPN");
        resetTrafficBaseline(profile);
        startStatsTicker(profile);
        startHealthMonitor(profile);
        maybeStartFloatingWindow();
        try {
            repositoryBridge.markLastUsed(profile.getId());
        } catch (Exception error) {
            log(LogLevel.WARNING, AppText.get(R.string.svc_last_used_failed), profile.getId(), "VPN");
        }
    }

    private void failDataPlaneVerification(
            VpnProfile profile,
            TunnelRuntime expectedRuntime,
            long generation,
            boolean afterReconnect,
            int reconnectAttempt,
            Throwable error
    ) {
        if (!claimDataPlaneVerification(profile, expectedRuntime, generation)) {
            return;
        }
        String detail = safeMessage(error, AppText.get(R.string.svc_no_outbound_answer));
        // When the physical network has gone away (airplane mode, mobile data or
        // Wi-Fi turned off) the raw transport error is meaningless to the user.
        // Report the real cause in plain language and keep the diagnostic code
        // only in the technical log line.
        boolean noPhysicalNetwork = findUsablePhysicalNetwork(null) == null;
        String userMessage = noPhysicalNetwork
                ? AppText.get(R.string.svc_no_internet_title) + " · " + AppText.get(R.string.svc_no_internet_fix)
                : AppText.get(R.string.svc_connection_error_title) + " · " + AppText.get(R.string.svc_connection_error_fix);
        String logMessage = userMessage + " [ROUTE-DATA-204] (" + detail + ")";

        if (!afterReconnect) {
            VpnConnectionState.Error state = new VpnConnectionState.Error(
                    userMessage,
                    profile.getName()
            );
            publishState(state);
            VpnNotificationHelper.update(this, state);
            log(LogLevel.ERROR, logMessage, profile.getId(), "VPN");
            cleanupTunnel();
            activeProfile = null;
            stopAfterCommand();
            return;
        }

        synchronized (tunnelLock) {
            if (tunnelRuntime == expectedRuntime) {
                tunnelManager.stop(tunnelRuntime);
                tunnelRuntime = null;
            }
        }
        reconnectFailureCount = Math.max(reconnectFailureCount, reconnectAttempt);
        int maxAttempts = activeNetworkPreferences != null
                ? activeNetworkPreferences.getValidatedReconnectAttempts()
                : repositoryBridge.networkPreferences().getValidatedReconnectAttempts();
        log(LogLevel.WARNING,
                AppText.get(R.string.svc_attempt_no_route, reconnectAttempt, maxAttempts, detail),
                profile.getId(), "NETWORK");
        if (repositoryBridge.autoReconnect()
                && reconnectFailureCount < maxAttempts
                && tunInterface != null
                && !intentionalDisconnect) {
            triggerReconnect(AppText.get(R.string.svc_data_path_silent));
        } else {
            finishReconnectExhausted(profile, maxAttempts, repositoryBridge.killSwitch());
        }
    }

    private boolean isCurrentDataPlaneVerification(
            VpnProfile profile,
            TunnelRuntime expectedRuntime,
            long generation
    ) {
        VpnProfile currentProfile = activeProfile;
        return !destroyed
                && !intentionalDisconnect
                && generation == dataPlaneVerificationGeneration
                && currentProfile != null
                && currentProfile.getId().equals(profile.getId())
                && tunnelRuntime == expectedRuntime;
    }

    private boolean claimDataPlaneVerification(
            VpnProfile profile,
            TunnelRuntime expectedRuntime,
            long generation
    ) {
        if (!isCurrentDataPlaneVerification(profile, expectedRuntime, generation)) {
            return false;
        }
        dataPlaneVerificationGeneration++;
        Future<?> verification = dataPlaneVerificationTask;
        Future<?> timeout = dataPlaneTimeoutTask;
        dataPlaneVerificationTask = null;
        dataPlaneTimeoutTask = null;
        cancelTask(verification);
        cancelTask(timeout);
        return true;
    }

    private void cancelDataPlaneVerification() {
        dataPlaneVerificationGeneration++;
        Future<?> verification = dataPlaneVerificationTask;
        Future<?> timeout = dataPlaneTimeoutTask;
        dataPlaneVerificationTask = null;
        dataPlaneTimeoutTask = null;
        cancelTask(verification);
        cancelTask(timeout);
    }

    private void startHealthMonitor(VpnProfile profile) {
        cancelTask(healthTask);
        healthTask = scheduler.scheduleWithFixedDelay(() -> {
            if (destroyed || intentionalDisconnect
                    || !(VpnRuntimeStateStore.currentConnectionState()
                    instanceof VpnConnectionState.Connected)) {
                return;
            }
            long expiresAt = profile.getExpiresAt();
            if (expiresAt > 0L) {
                long now = TrustedClock.INSTANCE.nowMillis();
                if (now > 0L && now >= expiresAt) {
                    String message = expiredMessage(expiresAt);
                    log(LogLevel.ERROR, message, profile.getId(), "VPN");
                    submit(() -> {
                        handleDisconnect();
                        publishState(new VpnConnectionState.Error(message, profile.getName(), "EXPIRED"));
                    });
                    return;
                }
            }
            if (!tunnelManager.isAlive(tunnelRuntime)) {
                log(LogLevel.WARNING, AppText.get(R.string.svc_health_transport),
                        profile.getId(), "CORE");
                triggerReconnect(AppText.get(R.string.svc_transport_failure));
                return;
            }
            Network expectedVpn = activeVpnNetwork;
            if (expectedVpn == null || !isExpectedOwnedVpnNetwork(expectedVpn)) {
                log(LogLevel.WARNING, AppText.get(R.string.svc_health_vpn),
                        profile.getId(), "VPN");
                triggerReconnect(AppText.get(R.string.svc_vpn_inactive));
            }
        }, 5L, 5L, TimeUnit.SECONDS);
    }

    private void startStatsTicker(VpnProfile profile) {
        cancelTask(statsTask);
        statsTask = scheduler.scheduleAtFixedRate(() -> {
            if (destroyed || intentionalDisconnect || tunnelRuntime == null) {
                return;
            }
            XrayTrafficDelta traffic = tunnelManager.drainTraffic();
            long received = Math.max(0L, traffic.getReceivedBytes());
            long sent = Math.max(0L, traffic.getSentBytes());
            sessionReceivedBytes += received;
            sessionSentBytes += sent;
            boolean alive = tunnelManager.isAlive(tunnelRuntime);
            long downBps = alive ? received : 0L;
            long upBps = alive ? sent : 0L;
            publishTraffic(new VpnTrafficStats(
                    sessionReceivedBytes,
                    sessionSentBytes,
                    downBps,
                    upBps,
                    reconnectCount,
                    verifiedLatencyMs,
                    physicalNetworkType,
                    profile.getConnectionModeLabel()
            ));
            // Keep the ongoing notification showing a near real-time speed.
            if (alive && VpnRuntimeStateStore.currentConnectionState() instanceof VpnConnectionState.Connected) {
                VpnNotificationHelper.updateSpeed(this, connectedState(profile), downBps, upBps);
            }
        }, 1L, 1L, TimeUnit.SECONDS);
    }

    private void resetTrafficBaseline(VpnProfile profile) {
        tunnelManager.drainTraffic();
        sessionReceivedBytes = 0L;
        sessionSentBytes = 0L;
        publishTraffic(new VpnTrafficStats(
                0L, 0L, 0L, 0L, reconnectCount, verifiedLatencyMs,
                physicalNetworkType, profile.getConnectionModeLabel()
        ));
    }

    private void cleanupTunnel() {
        cancelDataPlaneVerification();
        synchronized (tunnelLock) {
            try {
                tunnelManager.stop(tunnelRuntime);
            } catch (Throwable ignored) {
            }
            tunnelRuntime = null;
            try {
                if (tunInterface != null) {
                    tunInterface.close();
                }
            } catch (Throwable ignored) {
            }
            tunInterface = null;
            activeVpnNetwork = null;
        }
    }

    private void validateProfile(VpnProfile profile) {
        if (profile.getHost().trim().isEmpty()) {
            throw new IllegalArgumentException(AppText.get(R.string.svc_err_host));
        }
        if (profile.getPort() < 1 || profile.getPort() > 65_535) {
            throw new IllegalArgumentException(AppText.get(R.string.svc_err_port));
        }
        ConnectionMode mode = profile.getSelectedMode();
        if (!mode.getSupported()) {
            throw new IllegalArgumentException(AppText.get(R.string.svc_err_mode_unavailable, profile.getConnectionModeLabel()));
        }
        if (mode.isSsh()) {
            if (profile.getUsername().trim().isEmpty()) {
                throw new IllegalArgumentException(AppText.get(R.string.svc_err_ssh_user));
            }
            if (profile.getPassword().trim().isEmpty()) {
                throw new IllegalArgumentException(AppText.get(R.string.svc_err_ssh_password));
            }
        }
        if (mode == ConnectionMode.V2RAY && profile.getUsername().trim().isEmpty()) {
            throw new IllegalArgumentException(AppText.get(R.string.svc_err_uuid));
        }
        if ((mode == ConnectionMode.TROJAN || mode == ConnectionMode.UDP)
                && profile.getPassword().trim().isEmpty()) {
            throw new IllegalArgumentException(AppText.get(R.string.svc_err_auth));
        }
        if (mode.getRequiresSni() && profile.getSni().trim().isEmpty()) {
            throw new IllegalArgumentException(AppText.get(R.string.svc_err_sni));
        }
        if (mode.getRequiresPayload() && profile.getPayload().trim().isEmpty()) {
            throw new IllegalArgumentException(AppText.get(R.string.svc_err_payload));
        }
        if (mode.getRequiresProxy()) {
            if (profile.getProxy().getHost().trim().isEmpty()
                    || profile.getProxy().getPort() < 1
                    || profile.getProxy().getPort() > 65_535) {
                throw new IllegalArgumentException(AppText.get(R.string.svc_err_proxy));
            }
        }
    }

    /**
     * Profiles imported from an expiring file stop working at their expiry,
     * measured with the trusted network time, not the phone clock.
     */
    private void requireNotExpired(VpnProfile profile) {
        long expiresAt = profile.getExpiresAt();
        if (expiresAt <= 0L) return;
        long now = TrustedClock.INSTANCE.nowMillis();
        if (now <= 0L) {
            throw new IllegalStateException(getString(R.string.vpn_expiry_time_unavailable));
        }
        if (now >= expiresAt) {
            throw new ExpiredProfileException(expiredMessage(expiresAt));
        }
    }

    /** Thrown when the active or imported profile has passed its expiry date. */
    private static final class ExpiredProfileException extends IllegalStateException {
        ExpiredProfileException(String message) {
            super(message);
        }
    }

    private String expiredMessage(long expiresAt) {
        return getString(R.string.vpn_profile_expired,
                java.text.DateFormat.getDateTimeInstance(java.text.DateFormat.MEDIUM, java.text.DateFormat.SHORT)
                        .format(new java.util.Date(expiresAt)));
    }

    private void ensurePhysicalNetwork() {
        Network network = underlyingNetwork != null ? underlyingNetwork : findUsablePhysicalNetwork(null);
        if (network == null) {
            throw new IllegalStateException(AppText.get(R.string.svc_err_no_internet));
        }
        registerUnderlyingNetwork(network);
    }

    private ParcelFileDescriptor buildTunInterface(
            VpnProfile profile,
            NetworkPreferences preferences,
            AppRoutingPreferences appRouting
    ) {
        try {
            Builder builder = new Builder()
                    .setSession(profile.getName())
                    .setConfigureIntent(PendingIntent.getActivity(
                            this,
                            0,
                            new Intent(this, MainActivity.class)
                                    .addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP),
                            PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE
                    ))
                    .setMtu(preferences.getValidatedMtu())
                    .addAddress("10.20.0.2", 30)
                    .addRoute("0.0.0.0", 0)
                    .setBlocking(true);
            Network physicalNetwork = underlyingNetwork;
            if (physicalNetwork != null) {
                builder.setUnderlyingNetworks(new Network[]{physicalNetwork});
            }
            if (preferences.getIpMode().getCapturesIpv6()) {
                builder.addAddress("fd00:20::2", 126);
                builder.addRoute("::", 0);
            }
            if (preferences.getVpnDnsEnabled()) {
                for (String address : preferences.dnsServers()) {
                    if (preferences.getIpMode().getCapturesIpv6() || !address.contains(":")) {
                        try {
                            builder.addDnsServer(address);
                        } catch (Throwable ignored) {
                        }
                    }
                }
            }
            applyAppRouting(builder, appRouting);
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                builder.setMetered(false);
            }
            ParcelFileDescriptor established = builder.establish();
            if (established == null || !established.getFileDescriptor().valid()) {
                if (established != null) {
                    try { established.close(); } catch (Throwable ignored) { }
                }
                throw new IllegalStateException(
                        AppText.get(R.string.svc_err_tun_denied)
                );
            }
            return established;
        } catch (Throwable error) {
            log(LogLevel.ERROR, AppText.get(R.string.svc_err_tun_create, safeMessage(error, AppText.get(R.string.svc_no_detail))),
                    profile.getId(), "NETWORK");
            return null;
        }
    }

    /**
     * Builder.establish() creates the TUN descriptor, while ConnectivityManager
     * exposes the system-owned VPN network that drives Android's key indicator
     * and routing state. Connected is not published until both views agree.
     */
    private Network awaitAndroidVpnRegistration(VpnProfile profile) {
        long deadline = SystemClock.elapsedRealtime() + VPN_REGISTRATION_TIMEOUT_MS;
        while (!destroyed && !intentionalDisconnect && SystemClock.elapsedRealtime() < deadline) {
            ParcelFileDescriptor tun = tunInterface;
            if (tun == null || !tun.getFileDescriptor().valid()) {
                throw new IllegalStateException(AppText.get(R.string.svc_err_tun_closed));
            }
            Network vpn = findOwnedVpnNetwork();
            if (vpn != null) {
                log(LogLevel.SUCCESS,
                        AppText.get(R.string.svc_vpn_confirmed),
                        profile.getId(), "VPN");
                return vpn;
            }
            sleep(50L);
        }
        throw new IllegalStateException(
                AppText.get(R.string.svc_err_vpn_not_registered)
        );
    }

    @Nullable
    private Network findOwnedVpnNetwork() {
        if (connectivityManager == null) {
            return null;
        }
        for (Network candidate : availableNetworkSnapshot()) {
            if (isExpectedOwnedVpnNetwork(candidate)) {
                return candidate;
            }
        }
        return null;
    }

    /**
     * TRANSPORT_VPN alone can briefly describe a stale network while Android
     * replaces a TUN. Tie readiness to this app's UID, configured address and
     * default route so a previous VPN network cannot qualify a new session.
     */
    private boolean isExpectedOwnedVpnNetwork(Network candidate) {
        if (candidate == null || connectivityManager == null) {
            return false;
        }
        NetworkCapabilities capabilities = connectivityManager.getNetworkCapabilities(candidate);
        if (capabilities == null
                || !capabilities.hasTransport(NetworkCapabilities.TRANSPORT_VPN)) {
            return false;
        }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R
                && capabilities.getOwnerUid() != Process.myUid()) {
            return false;
        }

        LinkProperties properties = connectivityManager.getLinkProperties(candidate);
        if (properties == null) {
            return false;
        }
        boolean hasExpectedAddress = false;
        for (LinkAddress address : properties.getLinkAddresses()) {
            if (address.getAddress() != null
                    && "10.20.0.2".equals(address.getAddress().getHostAddress())) {
                hasExpectedAddress = true;
                break;
            }
        }
        if (!hasExpectedAddress) {
            return false;
        }
        for (RouteInfo route : properties.getRoutes()) {
            if (route.isDefaultRoute()
                    && route.getDestination() != null
                    && route.getDestination().getAddress() != null
                    && route.getDestination().getAddress().getAddress().length == 4) {
                return true;
            }
        }
        return false;
    }

    private void applyAppRouting(Builder builder, AppRoutingPreferences preferences) throws Exception {
        Set<String> normalized = preferences.getNormalizedPackages();
        List<String> packages = new ArrayList<>();
        for (String packageName : normalized) {
            if (!getPackageName().equals(packageName)) {
                packages.add(packageName);
            }
        }
        AppRoutingMode mode = preferences.getMode();
        if (mode == AppRoutingMode.ALL) {
            builder.addDisallowedApplication(getPackageName());
        } else if (mode == AppRoutingMode.ONLY_SELECTED) {
            if (packages.isEmpty()) {
                throw new IllegalStateException(AppText.get(R.string.svc_err_app_routing));
            }
            for (String packageName : packages) {
                builder.addAllowedApplication(packageName);
            }
        } else {
            builder.addDisallowedApplication(getPackageName());
            for (String packageName : packages) {
                builder.addDisallowedApplication(packageName);
            }
        }
    }

    private void registerPhysicalNetworkCallback() {
        NetworkRequest request = new NetworkRequest.Builder()
                .addCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)
                .addCapability(NetworkCapabilities.NET_CAPABILITY_NOT_VPN)
                .build();
        try {
            connectivityManager.registerNetworkCallback(request, networkCallback);
        } catch (Throwable error) {
            log(LogLevel.WARNING, AppText.get(R.string.svc_err_network_callback, safeMessage(error, "")),
                    null, "NETWORK");
        }
    }

    private void handlePhysicalNetworkLost(Network lost) {
        if (underlyingNetwork != null && !lost.equals(underlyingNetwork)) return;
        sleep(300L);
        Network replacement = findUsablePhysicalNetwork(lost);
        if (replacement != null) {
            registerUnderlyingNetwork(replacement);
            log(LogLevel.INFO, AppText.get(R.string.svc_network_changed, physicalNetworkType), profileId(), "NETWORK");
            return;
        }
        underlyingNetwork = null;
        physicalNetworkAvailable = false;
        physicalNetworkType = AppText.get(R.string.net_none);
        try {
            setUnderlyingNetworks(null);
        } catch (Throwable ignored) {
        }
        if (activeProfile != null && tunnelRuntime != null) {
            log(LogLevel.WARNING, AppText.get(R.string.svc_network_lost_protect),
                    profileId(), "NETWORK");
            triggerReconnect(AppText.get(R.string.svc_network_lost));
        }
    }

    private void registerUnderlyingNetwork(Network network) {
        if (network == null || connectivityManager == null) {
            return;
        }
        NetworkCapabilities capabilities = connectivityManager.getNetworkCapabilities(network);
        if (capabilities == null
                || !capabilities.hasCapability(NetworkCapabilities.NET_CAPABILITY_NOT_VPN)) {
            return;
        }
        underlyingNetwork = network;
        physicalNetworkAvailable =
                capabilities.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET);
        physicalNetworkType = PhysicalNetworkLabel.from(this, capabilities);
        try {
            setUnderlyingNetworks(new Network[]{network});
        } catch (Throwable ignored) {
        }
    }

    private Network findUsablePhysicalNetwork(@Nullable Network excluding) {
        if (connectivityManager == null) {
            return null;
        }
        Network active = connectivityManager.getActiveNetwork();
        if (active != null && !active.equals(excluding) && isUsablePhysicalNetwork(active)) {
            return active;
        }
        Network current = underlyingNetwork;
        if (current != null && !current.equals(excluding) && isUsablePhysicalNetwork(current)) {
            return current;
        }
        for (Network candidate : availableNetworkSnapshot()) {
            if (!candidate.equals(excluding) && isUsablePhysicalNetwork(candidate)) {
                return candidate;
            }
        }
        return null;
    }

    // The VPN app is excluded from its own routes. Startup needs a snapshot of
    // all visible networks to recognize its TUN independently of the default route.
    @SuppressWarnings("deprecation")
    private Network[] availableNetworkSnapshot() {
        return connectivityManager.getAllNetworks();
    }

    private boolean isUsablePhysicalNetwork(Network network) {
        NetworkCapabilities capabilities = connectivityManager.getNetworkCapabilities(network);
        return capabilities != null
                && capabilities.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)
                && capabilities.hasCapability(NetworkCapabilities.NET_CAPABILITY_NOT_VPN);
    }

    private void startPreparingForeground(String label) {
        VpnConnectionState.Connecting state = new VpnConnectionState.Connecting(label);
        publishState(state);
        startForeground(GhostNexoraApp.NOTIF_ID_VPN, VpnNotificationHelper.build(this, state));
    }

    private void publishState(VpnConnectionState state) {
        VpnRuntimeStateStore.publishConnectionState(state);
        try {
            sendBroadcast(VpnServiceContract.INSTANCE.stateIntent(this, state, runtimeLifetime));
        } catch (Throwable ignored) {
        }
    }

    private void publishTraffic(VpnTrafficStats stats) {
        VpnRuntimeStateStore.publishTrafficStats(stats);
        try {
            sendBroadcast(VpnServiceContract.INSTANCE.trafficIntent(this, stats));
        } catch (Throwable ignored) {
        }
    }

    private void broadcastCurrentRuntime() {
        try {
            sendBroadcast(VpnServiceContract.INSTANCE.stateIntent(
                    this, VpnRuntimeStateStore.currentConnectionState(), runtimeLifetime));
            sendBroadcast(VpnServiceContract.INSTANCE.trafficIntent(
                    this, VpnRuntimeStateStore.currentTrafficStats()));
        } catch (Throwable ignored) {
        }
    }

    private void maybeStartFloatingWindow() {
        try {
            if (repositoryBridge.floatingWindow()
                    && Build.VERSION.SDK_INT >= Build.VERSION_CODES.M
                    && Settings.canDrawOverlays(this)) {
                startService(new Intent(this, FloatingWindowService.class));
            }
        } catch (Throwable ignored) {
        }
    }

    private VpnConnectionState.Connected connectedState(VpnProfile profile) {
        return new VpnConnectionState.Connected(
                profile.getName(),
                profile.isLocked() ? "[OCULTO]" : profile.getHost(),
                sessionConnectedSince
        );
    }

    private void logConnectionSnapshot(VpnProfile profile) {
        String abi = Build.SUPPORTED_ABIS.length > 0 ? Build.SUPPORTED_ABIS[0] : "unknown";
        log(LogLevel.INFO,
                Build.MANUFACTURER + " " + Build.MODEL + " · Android " + Build.VERSION.SDK_INT + " · " + abi,
                profile.getId(), "SYSTEM");
        log(LogLevel.INFO,
                "Nexora Tunnel VPN " + BuildConfig.VERSION_NAME + " (" + BuildConfig.VERSION_CODE + ")",
                profile.getId(), "SYSTEM");
        log(LogLevel.INFO, AppText.get(R.string.svc_exit_network, physicalNetworkType), profile.getId(), "NETWORK");
        if (profile.isLocked()) {
            log(LogLevel.INFO,
                    AppText.get(R.string.svc_locked_snapshot),
                    profile.getId(), "PROTECTED");
        } else {
            log(LogLevel.INFO, AppText.get(R.string.svc_server, profile.getHost() + ":" + profile.getPort()),
                    profile.getId(), "NETWORK");
        }
    }

    private void log(LogLevel level, String message, @Nullable String profileId, String tag) {
        if (repositoryBridge == null || logExecutor.isShutdown()) {
            return;
        }
        try {
            logExecutor.execute(() -> {
                try {
                    repositoryBridge.log(level, message, profileId, tag);
                } catch (Throwable ignored) {
                }
            });
        } catch (Throwable ignored) {
        }
    }

    private String friendlyConnectionError(Throwable error, VpnProfile profile) {
        // A server-reported account/config expiry gets the clean localized
        // message instead of the raw SSH banner, so it is clearly told apart
        // from a network error or a wrong password.
        if (!(error instanceof ExpiredProfileException)) {
            try {
                com.ghostnexora.vpn.tunnel.VpnFailure failure =
                        com.ghostnexora.vpn.tunnel.ConnectionErrorCatalog.INSTANCE.classify(error, profile);
                if ("EXPIRED-ACCOUNT".equals(failure.getCode())) {
                    return failure.getTitle() + " · " + failure.getSolution();
                }
            } catch (Throwable ignored) {
            }
        }
        String detail = safeMessage(error, AppText.get(R.string.svc_connection_failed));
        return detail + " [" + profile.getConnectionModeLabel() + "]";
    }

    /** Stable category used by the connection toast on the home screen. */
    private String errorCode(Throwable error, VpnProfile profile) {
        if (error instanceof ExpiredProfileException) return "EXPIRED";
        try {
            return com.ghostnexora.vpn.tunnel.ConnectionErrorCatalog.INSTANCE.classify(error, profile).getCode();
        } catch (Throwable ignored) {
            return "";
        }
    }

    private void failStartup(String profileId, @Nullable VpnProfile profile, String message) {
        String name = profile != null ? profile.getName() : "";
        publishState(new VpnConnectionState.Error(message, name));
        log(LogLevel.ERROR, message, profileId, "SECURITY");
        stopAfterCommand();
    }

    private String profileId() {
        VpnProfile profile = activeProfile;
        return profile != null ? profile.getId() : null;
    }

    private static String safeMessage(Throwable error, String fallback) {
        Throwable current = error;
        while (current != null) {
            String message = current.getMessage();
            if (message != null && !message.trim().isEmpty()) {
                String normalized = message.replace('\n', ' ').trim();
                return normalized.length() <= 220 ? normalized : normalized.substring(0, 220);
            }
            current = current.getCause();
        }
        return fallback;
    }

    private static VpnTrafficStats emptyTraffic() {
        return new VpnTrafficStats(0L, 0L, 0L, 0L, 0, 0L, "--", "--");
    }

    private void stopAfterCommand() {
        int finishedStartId = commandStartId;
        mainHandler.post(() -> {
            // A newer start may have reached Android while the old tunnel was closing.
            if (!destroyed && stopSelfResult(finishedStartId)) {
                stopForeground(STOP_FOREGROUND_REMOVE);
            }
        });
    }

    private void submit(Runnable runnable) {
        if (!destroyed && !serviceExecutor.isShutdown()) {
            try {
                serviceExecutor.submit(runnable);
            } catch (Throwable ignored) {
            }
        }
    }

    private static void cancelTask(Future<?> task) {
        if (task != null) {
            task.cancel(true);
        }
    }

    private static void sleep(long millis) {
        try {
            Thread.sleep(millis);
        } catch (InterruptedException interrupted) {
            Thread.currentThread().interrupt();
        }
    }
}
