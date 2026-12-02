package com.ghostnexora.vpn.tunnel;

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
        status("[NETWORK] Preflight iniciado · " + profile.getHost() + ":" + profile.getPort());
        status("[SETTINGS] " + preferences.getIpMode().getLabel() + " · MTU " +
                preferences.getValidatedMtu() + " · " + preferences.getDnsMode().getLabel());
        if (profile.getSelectedMode() == ConnectionMode.DNSTT) {
            DnsTunnelProfile dns = DnsTunnelProfile.Companion.parse(profile.getPayload());
            if ("udp".equals(dns.getTransport())) {
                status(DnsTunnelProcess.probeUdp(appContext, dns)
                        ? "[DNS] El resolver UDP devuelve respuestas DNS"
                        : "[DNS] Sin respuesta al sondeo UDP; se probará el túnel");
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
                status("[NETWORK] Salida remota verificada · " + result.getLatencyMs() + " ms");
                return result;
            }
        }
        if (profile.getSelectedMode() == ConnectionMode.SSH_SLOWDNS) {
            DnsTunnelProfile dns = DnsTunnelProfile.forSlowDns(profile);
            if ("udp".equals(dns.getTransport())) {
                status(DnsTunnelProcess.probeUdp(appContext, dns)
                        ? "[DNS] El resolver UDP devuelve respuestas DNS"
                        : "[DNS] Sin respuesta al sondeo UDP; se probará el túnel");
            }
            try (DnsTunnelProcess transport = DnsTunnelProcess.start(appContext, dns)) {
                status("[SLOWDNS] Cliente DNS activo · " + dns.getTransport().toUpperCase(java.util.Locale.US) +
                        " · " + dns.getResolver());
                VpnProfile local = DnsTunnelProfile.localSshProfile(profile, transport.port);
                prepareSshRuntime(local);
                try (SshTunnelHandle sshHandle = sshEngine.connectWithSocks(local, dns.getDomain())) {
                    status("[SSH] Autenticación completada por SlowDNS");
                    String config = StableXrayConfigFactory.INSTANCE.build(local, sshHandle.getSocksPort(), preferences);
                    OutboundCheck result = xrayEngine.verifyOutbound(config);
                    status("[NETWORK] Salida remota verificada · " + result.getLatencyMs() + " ms");
                    return result;
                }
            }
        }
        if (profile.getSelectedMode().isSsh()) {
            prepareSshRuntime(profile);
            SshTunnelHandle sshHandle = sshEngine.connectWithSocks(profile);
            try {
                status("[SSH] Autenticación completada");
                status("[SOCKS] Bridge local listo · 127.0.0.1:" + sshHandle.getSocksPort());
                String config = StableXrayConfigFactory.INSTANCE.build(profile, sshHandle.getSocksPort(), preferences);
                status("[XRAY] Configuración preflight · " + StableXrayConfigFactory.INSTANCE.summary(profile, preferences));
                OutboundCheck result = xrayEngine.verifyOutbound(config);
                status("[NETWORK] Salida remota verificada · " + result.getLatencyMs() + " ms");
                return result;
            } finally {
                sshHandle.close();
                status("[SSH] Sesión preflight cerrada");
            }
        }
        String config = StableXrayConfigFactory.INSTANCE.build(profile, null, preferences);
        status("[XRAY] Configuración preflight · " + StableXrayConfigFactory.INSTANCE.summary(profile, preferences));
        OutboundCheck result = xrayEngine.verifyOutbound(config);
        status("[NETWORK] Salida remota verificada · " + result.getLatencyMs() + " ms");
        return result;
    }

    public synchronized TunnelRuntime start(VpnProfile profile, int tunFd, NetworkPreferences preferences) {
        requireSupported(profile);
        reportRuntimePlan(profile.getSelectedMode());
        status("[TUN] Adjuntando descriptor Android al core");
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
                status("[ERROR] OpenVPN detenido · " + shortMessage(error, 180));
                throw rethrow(error);
            }
            activeOpenVpn = tunnel;
            status("[NETWORK] OpenVPN activo · pendiente de validar la ruta de datos");
            return new TunnelRuntime(ConnectionMode.OPENVPN, null, null, tunnel);
        }
        if (profile.getSelectedMode() == ConnectionMode.SSH_SLOWDNS) {
            DnsTunnelProfile dns = DnsTunnelProfile.forSlowDns(profile);
            DnsTunnelProcess transport = DnsTunnelProcess.start(appContext, dns);
            SshTunnelHandle sshHandle = null;
            try {
                status("[SLOWDNS] Cliente DNS activo · " + dns.getTransport().toUpperCase(java.util.Locale.US) +
                        " · " + dns.getResolver());
                VpnProfile local = DnsTunnelProfile.localSshProfile(profile, transport.port);
                prepareSshRuntime(local);
                sshHandle = sshEngine.connectWithSocks(local, dns.getDomain());
                status("[SSH] Sesión autenticada por SlowDNS");
                status("[SOCKS] Bridge SSH activo · 127.0.0.1:" + sshHandle.getSocksPort());
                String config = StableXrayConfigFactory.INSTANCE.build(local, sshHandle.getSocksPort(), preferences);
                return startCore(profile, config, tunFd, sshHandle, transport, preferences);
            } catch (Throwable error) {
                xrayEngine.stop();
                if (sshHandle != null) sshHandle.close();
                transport.close();
                status("[ERROR] Cadena SlowDNS/SSH detenida · " + shortMessage(error, 180));
                throw rethrow(error);
            }
        }
        if (profile.getSelectedMode().isSsh()) {
            prepareSshRuntime(profile);
            SshTunnelHandle sshHandle = sshEngine.connectWithSocks(profile);
            try {
                status("[SSH] Sesión autenticada y cifrada");
                status("[SOCKS] Bridge SSH activo · 127.0.0.1:" + sshHandle.getSocksPort());
                String config = StableXrayConfigFactory.INSTANCE.build(profile, sshHandle.getSocksPort(), preferences);
                return startCore(profile, config, tunFd, sshHandle, null, preferences);
            } catch (Throwable error) {
                xrayEngine.stop();
                sshHandle.close();
                status("[ERROR] Cadena SSH/TUN detenida · " + shortMessage(error, 180));
                throw rethrow(error);
            }
        }
        String config = StableXrayConfigFactory.INSTANCE.build(profile, null, preferences);
        try {
            return startCore(profile, config, tunFd, null, null, preferences);
        } catch (Throwable error) {
            xrayEngine.stop();
            status("[ERROR] Xray/TUN detenido · " + shortMessage(error, 180));
            throw rethrow(error);
        }
    }

    private TunnelRuntime startCore(VpnProfile profile, String config, int tunFd, SshTunnelHandle sshHandle,
                                    DnsTunnelProcess dnsTransport, NetworkPreferences preferences) {
        status("[XRAY] " + StableXrayConfigFactory.INSTANCE.summary(profile, preferences));
        status(preferences.getVpnDnsEnabled()
                ? "[DNS] " + preferences.getDnsMode().getLabel() + " · " + String.join(", ", preferences.dnsServers())
                : "[DNS] DNS del sistema · sin resolver configurado por la VPN");
        status("[ROUTING] Regla explícita TUN → proxy · TCP/UDP según capacidad del runtime");
        xrayEngine.start(config, tunFd);
        status("[TUN] Xray Core conectado a la interfaz Android");
        status("[NETWORK] Core activo · pendiente de validar la ruta de datos");
        return new TunnelRuntime(profile.getSelectedMode(), sshHandle, dnsTransport);
    }

    private void prepareSshRuntime(VpnProfile profile) {
        JschRuntime.install(onCoreStatus);
        status(profile.getSelectedMode() == ConnectionMode.SSH_SLOWDNS
                ? "[NETWORK] SSH por el cliente SlowDNS local · 127.0.0.1:" + profile.getPort()
                : "[NETWORK] Transporte TCP · " + profile.getHost() + ":" + profile.getPort());
        if (profile.getSelectedMode().getRequiresProxy()) {
            status("[PROXY] " + profile.getProxy().getType().toUpperCase() + " · " + profile.getProxy().getHost() + ":" + profile.getProxy().getPort());
        }
        if (profile.getSelectedMode().getUsesTls()) {
            String sni = profile.getSni().trim().isEmpty() ? profile.getHost() : profile.getSni();
            status("[TLS] Handshake SNI · " + sni + " · " + profile.getSelectedTlsVerificationMode().getLabel());
        }
        if (profile.getSelectedMode().isWebSocket()) {
            status("[WS] Solicitud WebSocket preparada · se espera HTTP 101 Switching Protocols");
        } else if (profile.getSelectedMode().getRequiresPayload()) {
            status("[PAYLOAD] Inyección HTTP preparada · contenido protegido");
        }
        if (!profile.getUdpgw().trim().isEmpty()) status("[UDPGW] UDP por SSH habilitado · " + profile.getUdpgw().trim());
        status("[SSH] Iniciando intercambio de claves y autenticación");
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
            status("[NETWORK] Verificando respuesta DNS por el túnel OpenVPN");
            try {
                return tunnel.verify();
            } catch (RuntimeException error) {
                throw new IllegalStateException(
                        "El túnel OpenVPN no entregó una respuesta válida: " + shortMessage(error, 180), error);
            }
        }
        SshTunnelHandle ssh = runtime.sshHandle();
        status(ssh == null
                ? "[NETWORK] Validando salida desde el Xray activo → proxy del perfil"
                : "[NETWORK] Verificando respuesta HTTPS por el bridge SSH autenticado");
        try {
            OutboundCheck check = ssh == null
                    ? xrayEngine.verifyActiveOutbound()
                    : SshOutboundProbe.verify(ssh.getSocksPort());
            status("[NETWORK] Salida del perfil verificada · " + check.getLatencyMs() + " ms");
            return check;
        } catch (Exception error) {
            throw new IllegalStateException(
                    "El transporte activo no entregó una respuesta válida: " + shortMessage(error, 180),
                    error
            );
        }
    }

    public synchronized void stop(TunnelRuntime runtime) {
        if (runtime == null && !xrayEngine.isRunning() && activeOpenVpn == null) return;
        status("[TUN] Deteniendo core y liberando transporte");
        try { xrayEngine.stop(); } catch (Throwable ignored) { }
        try { if (runtime != null) runtime.closeTransport(); } catch (Throwable ignored) { }
        activeOpenVpn = null;
    }

    public boolean isAlive(TunnelRuntime runtime) {
        if (runtime != null && runtime.openVpn() != null) return runtime.openVpn().isAlive();
        return runtime != null && xrayEngine.isRunning() && runtime.hasConnectedSshSession() && runtime.hasLiveDnsTransport();
    }

    public String coreVersion() { return xrayEngine.version(); }

    public boolean isSupported(ConnectionMode mode) {
        if (mode == null || !mode.getSupported()) return false;
        try { NativeRuntimeArchitecture.plan(mode); return true; } catch (Throwable ignored) { return false; }
    }

    private static void requireSupported(VpnProfile profile) {
        if (profile == null) throw new IllegalArgumentException("profile == null");
        if (!profile.getSelectedMode().getSupported()) throw new IllegalArgumentException("Mode " + profile.getConnectionModeLabel() + " is not enabled");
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
        return error != null ? error.getClass().getSimpleName() : "sin detalle";
    }
}
