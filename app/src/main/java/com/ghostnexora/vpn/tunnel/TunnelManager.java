package com.ghostnexora.vpn.tunnel;

import com.ghostnexora.vpn.util.AppText;
import com.ghostnexora.vpn.R;

import android.content.Context;

import com.ghostnexora.vpn.data.model.ConnectionMode;
import com.ghostnexora.vpn.data.model.NetworkPreferences;
import com.ghostnexora.vpn.data.model.VpnProfile;

import kotlin.Unit;
import kotlin.jvm.functions.Function1;

/** Coordinates the Java SSH/Xray VPN runtime and Android TUN attachment. */
public final class TunnelManager {
    private final Function1<? super String, Unit> onCoreStatus;
    private final SshTunnelEngine sshEngine;
    private final XrayCoreEngine xrayEngine;
    private final Context appContext;
    private final PhysicalNetworkSocketConnector openVpnConnector;
    private volatile OpenVpnTunnel activeOpenVpn;

    public TunnelManager(Context context, Function1<? super String, Unit> onCoreStatus) {
        if (context == null) throw new IllegalArgumentException("context == null");
        this.onCoreStatus = onCoreStatus != null ? onCoreStatus : ignored -> Unit.INSTANCE;
        this.appContext = context.getApplicationContext();
        this.sshEngine = new SshTunnelEngine(appContext, this.onCoreStatus);
        this.xrayEngine = new XrayCoreEngine(appContext, this.onCoreStatus);
        this.openVpnConnector = new PhysicalNetworkSocketConnector(appContext, this.onCoreStatus);
    }

    public TunnelManager(Context context) {
        this(context, ignored -> Unit.INSTANCE);
    }

    public synchronized OutboundCheck verify(VpnProfile profile, NetworkPreferences preferences) {
        requireSupported(profile);
        reportRuntimePlan(profile.getSelectedMode());
        status("[NETWORK] " + AppText.get(R.string.tm_01, profile.getHost(), profile.getPort()));
        status("[SETTINGS] " + preferences.getIpMode().getLabel() + " · MTU " +
                preferences.getValidatedMtu() + " · " + preferences.getDnsMode().getLabel());
        if (profile.getSelectedMode() == ConnectionMode.DNSTT) {
            DnsTunnelProfile dns = DnsTunnelProfile.Companion.parse(profile.getPayload());
            if ("udp".equals(dns.getTransport())) {
                status(DnsTunnelProcess.probeUdp(appContext, dns)
                        ? "[DNS] " + AppText.get(R.string.tm_02)
                        : "[DNS] " + AppText.get(R.string.tm_03));
            }
            try (DnsTunnelProcess transport = DnsTunnelProcess.start(appContext, dns)) {
                String config = StableXrayConfigFactory.INSTANCE.buildDnstt(dns.getBackend(), transport.port, preferences);
                return xrayEngine.verifyOutbound(config);
            }
        }
        if (profile.getSelectedMode() == ConnectionMode.OPENVPN) {
            try (OpenVpnTunnel tunnel = new OpenVpnTunnel(profile, preferences, openVpnConnector, onCoreStatus)) {
                tunnel.start(-1);
                OutboundCheck result = tunnel.verify();
                status("[NETWORK] " + AppText.get(R.string.tm_04, result.getLatencyMs()));
                return result;
            }
        }
        if (profile.getSelectedMode() == ConnectionMode.SSH_SLOWDNS) {
            DnsTunnelProfile dns = DnsTunnelProfile.forSlowDns(profile);
            if ("udp".equals(dns.getTransport())) {
                status(DnsTunnelProcess.probeUdp(appContext, dns)
                        ? "[DNS] " + AppText.get(R.string.tm_02)
                        : "[DNS] " + AppText.get(R.string.tm_03));
            }
            try (DnsTunnelProcess transport = DnsTunnelProcess.start(appContext, dns)) {
                status("[SLOWDNS] " + AppText.get(R.string.tm_07, dns.getTransport().toUpperCase(java.util.Locale.US), dns.getResolver()));
                VpnProfile local = DnsTunnelProfile.localSshProfile(profile, transport.port);
                prepareSshRuntime(local);
                try (SshTunnelHandle sshHandle = sshEngine.connectWithSocks(local, dns.getDomain())) {
                    status("[SSH] " + AppText.get(R.string.tm_08));
                    String config = StableXrayConfigFactory.INSTANCE.build(local, sshHandle.getSocksPort(), preferences);
                    OutboundCheck result = xrayEngine.verifyOutbound(config);
                    status("[NETWORK] " + AppText.get(R.string.tm_04, result.getLatencyMs()));
                    return result;
                }
            }
        }
        if (profile.getSelectedMode() == ConnectionMode.TUIC) {
            try (SingboxTunnelProcess singbox = SingboxTunnelProcess.start(appContext, profile)) {
                status("[SINGBOX] " + AppText.get(R.string.tm_singbox, singbox.port));
                String config = StableXrayConfigFactory.INSTANCE.build(profile, singbox.port, preferences);
                OutboundCheck result = xrayEngine.verifyOutbound(config);
                status("[NETWORK] " + AppText.get(R.string.tm_04, result.getLatencyMs()));
                return result;
            }
        }
        if (profile.getSelectedMode().isSsh()) {
            prepareSshRuntime(profile);
            SshTunnelHandle sshHandle = sshEngine.connectWithSocks(profile);
            try {
                status("[SSH] " + AppText.get(R.string.tm_10));
                status("[SOCKS] " + AppText.get(R.string.tm_11, sshHandle.getSocksPort()));
                String config = StableXrayConfigFactory.INSTANCE.build(profile, sshHandle.getSocksPort(), preferences);
                status("[XRAY] " + AppText.get(R.string.tm_12, StableXrayConfigFactory.INSTANCE.summary(profile, preferences)));
                OutboundCheck result = xrayEngine.verifyOutbound(config);
                status("[NETWORK] " + AppText.get(R.string.tm_04, result.getLatencyMs()));
                return result;
            } finally {
                sshHandle.close();
                status("[SSH] " + AppText.get(R.string.tm_14));
            }
        }
        String config = StableXrayConfigFactory.INSTANCE.build(profile, null, preferences);
        status("[XRAY] " + AppText.get(R.string.tm_12, StableXrayConfigFactory.INSTANCE.summary(profile, preferences)));
        OutboundCheck result = xrayEngine.verifyOutbound(config);
        status("[NETWORK] " + AppText.get(R.string.tm_04, result.getLatencyMs()));
        return result;
    }

    public synchronized TunnelRuntime start(VpnProfile profile, int tunFd, NetworkPreferences preferences) {
        requireSupported(profile);
        reportRuntimePlan(profile.getSelectedMode());
        status("[TUN] " + AppText.get(R.string.tm_17));
        if (profile.getSelectedMode() == ConnectionMode.DNSTT) {
            DnsTunnelProfile dns = DnsTunnelProfile.Companion.parse(profile.getPayload());
            DnsTunnelProcess transport = DnsTunnelProcess.start(appContext, dns);
            try {
                String config = StableXrayConfigFactory.INSTANCE.buildDnstt(dns.getBackend(), transport.port, preferences);
                return startCore(profile, config, tunFd, null, transport, preferences);
            } catch (Throwable error) {
                xrayEngine.stop();
                transport.close();
                throw rethrow(error);
            }
        }
        if (profile.getSelectedMode() == ConnectionMode.OPENVPN) {
            OpenVpnTunnel tunnel = new OpenVpnTunnel(profile, preferences, openVpnConnector, onCoreStatus);
            try {
                tunnel.start(tunFd);
            } catch (Throwable error) {
                tunnel.close();
                status("[ERROR] " + AppText.get(R.string.tm_18, shortMessage(error, 180)));
                throw rethrow(error);
            }
            activeOpenVpn = tunnel;
            status("[NETWORK] " + AppText.get(R.string.tm_19));
            return new TunnelRuntime(ConnectionMode.OPENVPN, null, null, tunnel);
        }
        if (profile.getSelectedMode() == ConnectionMode.SSH_SLOWDNS) {
            DnsTunnelProfile dns = DnsTunnelProfile.forSlowDns(profile);
            DnsTunnelProcess transport = DnsTunnelProcess.start(appContext, dns);
            SshTunnelHandle sshHandle = null;
            try {
                status("[SLOWDNS] " + AppText.get(R.string.tm_07, dns.getTransport().toUpperCase(java.util.Locale.US), dns.getResolver()));
                VpnProfile local = DnsTunnelProfile.localSshProfile(profile, transport.port);
                prepareSshRuntime(local);
                sshHandle = sshEngine.connectWithSocks(local, dns.getDomain());
                status("[SSH] " + AppText.get(R.string.tm_21));
                status("[SOCKS] " + AppText.get(R.string.tm_22, sshHandle.getSocksPort()));
                String config = StableXrayConfigFactory.INSTANCE.build(local, sshHandle.getSocksPort(), preferences);
                return startCore(profile, config, tunFd, sshHandle, transport, preferences);
            } catch (Throwable error) {
                xrayEngine.stop();
                if (sshHandle != null) sshHandle.close();
                transport.close();
                status("[ERROR] " + AppText.get(R.string.tm_23, shortMessage(error, 180)));
                throw rethrow(error);
            }
        }
        if (profile.getSelectedMode() == ConnectionMode.TUIC) {
            SingboxTunnelProcess singbox = SingboxTunnelProcess.start(appContext, profile);
            try {
                status("[SINGBOX] " + AppText.get(R.string.tm_singbox, singbox.port));
                String config = StableXrayConfigFactory.INSTANCE.build(profile, singbox.port, preferences);
                return startCore(profile, config, tunFd, null, null, singbox, preferences);
            } catch (Throwable error) {
                xrayEngine.stop();
                singbox.close();
                status("[ERROR] " + AppText.get(R.string.tm_27, shortMessage(error, 180)));
                throw rethrow(error);
            }
        }
        if (profile.getSelectedMode().isSsh()) {
            prepareSshRuntime(profile);
            SshTunnelHandle sshHandle = sshEngine.connectWithSocks(profile);
            try {
                status("[SSH] " + AppText.get(R.string.tm_24));
                status("[SOCKS] " + AppText.get(R.string.tm_22, sshHandle.getSocksPort()));
                String config = StableXrayConfigFactory.INSTANCE.build(profile, sshHandle.getSocksPort(), preferences);
                return startCore(profile, config, tunFd, sshHandle, null, preferences);
            } catch (Throwable error) {
                xrayEngine.stop();
                sshHandle.close();
                status("[ERROR] " + AppText.get(R.string.tm_26, shortMessage(error, 180)));
                throw rethrow(error);
            }
        }
        String config = StableXrayConfigFactory.INSTANCE.build(profile, null, preferences);
        try {
            return startCore(profile, config, tunFd, null, null, preferences);
        } catch (Throwable error) {
            xrayEngine.stop();
            status("[ERROR] " + AppText.get(R.string.tm_27, shortMessage(error, 180)));
            throw rethrow(error);
        }
    }

    private TunnelRuntime startCore(VpnProfile profile, String config, int tunFd, SshTunnelHandle sshHandle,
                                    DnsTunnelProcess dnsTransport, NetworkPreferences preferences) {
        return startCore(profile, config, tunFd, sshHandle, dnsTransport, null, preferences);
    }

    private TunnelRuntime startCore(VpnProfile profile, String config, int tunFd, SshTunnelHandle sshHandle,
                                    DnsTunnelProcess dnsTransport, SingboxTunnelProcess singbox,
                                    NetworkPreferences preferences) {
        status("[XRAY] " + StableXrayConfigFactory.INSTANCE.summary(profile, preferences));
        status(preferences.getVpnDnsEnabled()
                ? "[DNS] " + preferences.getDnsMode().getLabel() + " · " + String.join(", ", preferences.dnsServers())
                : "[DNS] " + AppText.get(R.string.tm_28));
        status("[ROUTING] " + AppText.get(R.string.tm_29));
        xrayEngine.start(config, tunFd);
        status("[TUN] " + AppText.get(R.string.tm_30));
        status("[NETWORK] " + AppText.get(R.string.tm_31));
        return new TunnelRuntime(profile.getSelectedMode(), sshHandle, dnsTransport, null, singbox);
    }

    private void prepareSshRuntime(VpnProfile profile) {
        JschRuntime.install(onCoreStatus);
        status(profile.getSelectedMode() == ConnectionMode.SSH_SLOWDNS
                ? "[NETWORK] " + AppText.get(R.string.tm_32, profile.getPort())
                : "[NETWORK] " + AppText.get(R.string.tm_33, profile.getHost(), profile.getPort()));
        if (profile.getSelectedMode().getRequiresProxy()) {
            status("[PROXY] " + profile.getProxy().getType().toUpperCase() + " · " + profile.getProxy().getHost() + ":" + profile.getProxy().getPort());
        }
        if (profile.getSelectedMode().getUsesTls()) {
            String sni = profile.getSni().trim().isEmpty() ? profile.getHost() : profile.getSni();
            status("[TLS] " + AppText.get(R.string.tm_34, sni, profile.getSelectedTlsVerificationMode().getLabel()));
        }
        if (profile.getSelectedMode().isWebSocket()) {
            status("[WS] " + AppText.get(R.string.tm_35));
        } else if (profile.getSelectedMode().getRequiresPayload()) {
            status("[PAYLOAD] " + AppText.get(R.string.tm_36));
        }
        if (!profile.getUdpgw().trim().isEmpty()) status("[UDPGW] " + AppText.get(R.string.tm_37, profile.getUdpgw().trim()));
        status("[SSH] " + AppText.get(R.string.tm_38));
    }

    private void reportRuntimePlan(ConnectionMode mode) {
        NativeRuntimePlan plan = NativeRuntimeArchitecture.plan(mode);
        status("[CORE] " + NativeRuntimeArchitecture.statusLine(mode));
        status("[ROUTING] " + plan.getLimitations());
    }

    public XrayTrafficDelta drainTraffic() {
        OpenVpnTunnel tunnel = activeOpenVpn;
        if (tunnel != null) return tunnel.drainTraffic();
        return xrayEngine.drainProxyTraffic();
    }

    public OutboundCheck verifyActiveDataPlane(TunnelRuntime runtime) {
        OpenVpnTunnel tunnel = runtime.openVpn();
        if (tunnel != null) {
            status("[NETWORK] " + AppText.get(R.string.tm_39));
            try {
                return tunnel.verify();
            } catch (RuntimeException error) {
                throw new IllegalStateException(
                        AppText.get(R.string.tm_40, shortMessage(error, 180)), error);
            }
        }
        SshTunnelHandle ssh = runtime.sshHandle();
        status(ssh == null
                ? "[NETWORK] " + AppText.get(R.string.tm_41)
                : "[NETWORK] " + AppText.get(R.string.tm_42));
        try {
            OutboundCheck check = ssh == null
                    ? xrayEngine.verifyActiveOutbound()
                    : SshOutboundProbe.verify(ssh.getSocksPort());
            status("[NETWORK] " + AppText.get(R.string.tm_43, check.getLatencyMs()));
            return check;
        } catch (Exception error) {
            throw new IllegalStateException(
                    AppText.get(R.string.tm_44, shortMessage(error, 180)),
                    error
            );
        }
    }

    public synchronized void stop(TunnelRuntime runtime) {
        if (runtime == null && !xrayEngine.isRunning() && activeOpenVpn == null) return;
        status("[TUN] " + AppText.get(R.string.tm_45));
        try { xrayEngine.stop(); } catch (Throwable ignored) { }
        try { if (runtime != null) runtime.closeTransport(); } catch (Throwable ignored) { }
        activeOpenVpn = null;
    }

    public boolean isAlive(TunnelRuntime runtime) {
        if (runtime != null && runtime.openVpn() != null) return runtime.openVpn().isAlive();
        return runtime != null && xrayEngine.isRunning() && runtime.hasConnectedSshSession()
                && runtime.hasLiveDnsTransport() && runtime.hasLiveSingbox();
    }

    public String coreVersion() { return xrayEngine.version(); }

    public boolean isSupported(ConnectionMode mode) {
        if (mode == null || !mode.getSupported()) return false;
        try { NativeRuntimeArchitecture.plan(mode); return true; } catch (Throwable ignored) { return false; }
    }

    private static void requireSupported(VpnProfile profile) {
        if (profile == null) throw new IllegalArgumentException("profile == null");
        if (!profile.getSelectedMode().getSupported()) throw new IllegalArgumentException(AppText.get(R.string.tm_46, profile.getConnectionModeLabel()));
    }

    private void status(String message) { onCoreStatus.invoke(message); }

    private static RuntimeException rethrow(Throwable error) {
        return error instanceof RuntimeException ? (RuntimeException) error : new IllegalStateException(shortMessage(error, 180), error);
    }

    private static String shortMessage(Throwable error, int max) {
        Throwable current = error;
        while (current != null) {
            String message = current.getMessage();
            if (message != null && !message.trim().isEmpty()) {
                String clean = message.replace('\n', ' ').trim();
                return clean.length() <= max ? clean : clean.substring(0, max);
            }
            current = current.getCause();
        }
        return error != null ? error.getClass().getSimpleName() : AppText.get(R.string.tm_no_detail);
    }
}
