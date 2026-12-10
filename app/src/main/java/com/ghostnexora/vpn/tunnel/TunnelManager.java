package com.ghostnexora.vpn.tunnel;

import com.ghostnexora.vpn.util.AppText;
import com.ghostnexora.vpn.R;

import android.content.Context;

import com.ghostnexora.vpn.data.model.ConnectionMode;
import com.ghostnexora.vpn.data.model.FastDnsOptions;
import com.ghostnexora.vpn.data.model.NetworkPreferences;
import com.ghostnexora.vpn.data.model.VpnProfile;
import com.ghostnexora.vpn.tunnel.openvpn.OvpnConfig;
import com.ghostnexora.vpn.tunnel.openvpn.OvpnException;
import com.jcraft.jsch.JSchException;

import java.io.IOException;
import java.net.InetSocketAddress;
import java.net.ServerSocket;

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
        if (profile.getSelectedMode() == ConnectionMode.OPENVPN_SSH) {
            // First chain of the app: SSH up, then OpenVPN over TCP through
            // a local forwarding of that session. The SOCKS bridge of
            // connectWithSocks is not used here; the chain uses forwarding.
            OvpnConfig config = parseOvpn(profile);
            OvpnConfig.Remote remote = firstTcpRemote(config, R.string.tm_openvpn_ssh_tcp);
            int localPort = reserveLocalPort();
            prepareSshRuntime(profile);
            try (SshTunnelHandle sshHandle = sshEngine.connectWithSocks(profile)) {
                status("[SSH] " + AppText.get(R.string.tm_10));
                forwardSshPort(sshHandle, localPort, remote.host, remote.port);
                status("[SSH] " + AppText.get(R.string.tm_openvpn_ssh_forward_ok, localPort, remote.host, remote.port));
                try (OpenVpnTunnel tunnel = new OpenVpnTunnel(profile, preferences, openVpnConnector, onCoreStatus)) {
                    tunnel.start(-1, "127.0.0.1", localPort, true);
                    OutboundCheck result = tunnel.verify();
                    status("[NETWORK] " + AppText.get(R.string.tm_04, result.getLatencyMs()));
                    return result;
                }
            }
        }
        if (profile.getSelectedMode() == ConnectionMode.FASTDNS) {
            // DNS -> OpenVPN: the DNS tunnel up, then OpenVPN over TCP
            // against its local port. The bundled DNSTT client only
            // forwards TCP streams, so the .ovpn profile must be TCP.
            FastDnsOptions options = parseFastDns(profile);
            DnsTunnelProfile dns = DnsTunnelProfile.Companion.forFastDns(options, profile);
            if ("udp".equals(dns.getTransport())) {
                status(DnsTunnelProcess.probeUdp(appContext, dns)
                        ? "[DNS] " + AppText.get(R.string.tm_02)
                        : "[DNS] " + AppText.get(R.string.tm_03));
            }
            try (DnsTunnelProcess transport = DnsTunnelProcess.start(appContext, dns, options.getLocalPortValue())) {
                status("[DNS] " + AppText.get(R.string.tm_07, dns.getTransport().toUpperCase(java.util.Locale.US), dns.getResolver()));
                OvpnConfig config = parseOvpnText(options.getOvpnProfile());
                firstTcpRemote(config, R.string.tm_fastdns_tcp);
                try (OpenVpnTunnel tunnel = new OpenVpnTunnel(profile, preferences, openVpnConnector, onCoreStatus)) {
                    tunnel.start(-1, options.getOvpnProfile(), "127.0.0.1", transport.port, true);
                    OutboundCheck result = tunnel.verify();
                    status("[NETWORK] " + AppText.get(R.string.tm_04, result.getLatencyMs()));
                    return result;
                }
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
        if (profile.getSelectedMode().isSingbox()) {
            try (SingboxTunnelProcess singbox = SingboxTunnelProcess.start(appContext, profile)) {
                status("[SINGBOX] " + AppText.get(R.string.tm_singbox, singbox.port));
                String config = StableXrayConfigFactory.INSTANCE.build(profile, singbox.port, preferences);
                OutboundCheck result = xrayEngine.verifyOutbound(config);
                status("[NETWORK] " + AppText.get(R.string.tm_04, result.getLatencyMs()));
                return result;
            }
        }
        if (profile.getSelectedMode() == ConnectionMode.HCR) {
            prepareSshRuntime(profile);
            try (HcrTunnelHandle hcrHandle = new HcrTunnelEngine(appContext, onCoreStatus).connectWithSocks(profile)) {
                status("[HCR] " + AppText.get(R.string.tm_hcr, hcrHandle.getSocksPort()));
                String config = StableXrayConfigFactory.INSTANCE.build(profile, hcrHandle.getSocksPort(), preferences);
                OutboundCheck result = xrayEngine.verifyOutbound(config);
                status("[NETWORK] " + AppText.get(R.string.tm_04, result.getLatencyMs()));
                return result;
            }
        }
        if (profile.getSelectedMode() == ConnectionMode.BHTTP) {
            prepareSshRuntime(profile);
            try (BhttpTunnelHandle bhttpHandle = new BhttpTunnelEngine(appContext, onCoreStatus).connectWithSocks(profile)) {
                status("[BHTTP] " + AppText.get(R.string.tm_bhttp, bhttpHandle.getSocksPort()));
                String config = StableXrayConfigFactory.INSTANCE.build(profile, bhttpHandle.getSocksPort(), preferences);
                OutboundCheck result = xrayEngine.verifyOutbound(config);
                status("[NETWORK] " + AppText.get(R.string.tm_04, result.getLatencyMs()));
                return result;
            }
        }
        if (profile.getSelectedMode() == ConnectionMode.NAIVE) {
            try (NaiveTunnelProcess naive = NaiveTunnelProcess.start(appContext, profile)) {
                status("[NAIVE] " + AppText.get(R.string.tm_naive, naive.port));
                String config = StableXrayConfigFactory.INSTANCE.build(profile, naive.port, preferences);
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
        if (profile.getSelectedMode() == ConnectionMode.OPENVPN_SSH) {
            OvpnConfig config = parseOvpn(profile);
            OvpnConfig.Remote remote = firstTcpRemote(config, R.string.tm_openvpn_ssh_tcp);
            int localPort = reserveLocalPort();
            prepareSshRuntime(profile);
            SshTunnelHandle sshHandle = sshEngine.connectWithSocks(profile);
            try {
                status("[SSH] " + AppText.get(R.string.tm_24));
                forwardSshPort(sshHandle, localPort, remote.host, remote.port);
                status("[SSH] " + AppText.get(R.string.tm_openvpn_ssh_forward_ok, localPort, remote.host, remote.port));
                OpenVpnTunnel tunnel = new OpenVpnTunnel(profile, preferences, openVpnConnector, onCoreStatus);
                try {
                    tunnel.start(tunFd, "127.0.0.1", localPort, true);
                } catch (Throwable error) {
                    tunnel.close();
                    throw rethrow(error);
                }
                activeOpenVpn = tunnel;
                status("[NETWORK] " + AppText.get(R.string.tm_19));
                return new TunnelRuntime(ConnectionMode.OPENVPN_SSH, sshHandle, null, tunnel);
            } catch (Throwable error) {
                sshHandle.close();
                status("[ERROR] " + AppText.get(R.string.tm_openvpn_ssh_stop, shortMessage(error, 180)));
                throw rethrow(error);
            }
        }
        if (profile.getSelectedMode() == ConnectionMode.FASTDNS) {
            // No explicit route for the DNS server is needed: the service
            // keeps its own package (and therefore the DNSTT child process)
            // outside the TUN in every routing mode, so the resolver
            // traffic never enters the tunnel and cannot loop.
            FastDnsOptions options = parseFastDns(profile);
            DnsTunnelProfile dns = DnsTunnelProfile.Companion.forFastDns(options, profile);
            DnsTunnelProcess transport = DnsTunnelProcess.start(appContext, dns, options.getLocalPortValue());
            try {
                status("[DNS] " + AppText.get(R.string.tm_07, dns.getTransport().toUpperCase(java.util.Locale.US), dns.getResolver()));
                OvpnConfig config = parseOvpnText(options.getOvpnProfile());
                firstTcpRemote(config, R.string.tm_fastdns_tcp);
                OpenVpnTunnel tunnel = new OpenVpnTunnel(profile, preferences, openVpnConnector, onCoreStatus);
                try {
                    tunnel.start(tunFd, options.getOvpnProfile(), "127.0.0.1", transport.port, true);
                } catch (Throwable error) {
                    tunnel.close();
                    throw rethrow(error);
                }
                activeOpenVpn = tunnel;
                status("[NETWORK] " + AppText.get(R.string.tm_19));
                return new TunnelRuntime(ConnectionMode.FASTDNS, null, transport, tunnel);
            } catch (Throwable error) {
                transport.close();
                status("[ERROR] " + AppText.get(R.string.tm_fastdns_stop, shortMessage(error, 180)));
                throw rethrow(error);
            }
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
        if (profile.getSelectedMode().isSingbox()) {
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
        if (profile.getSelectedMode() == ConnectionMode.HCR) {
            prepareSshRuntime(profile);
            HcrTunnelHandle hcrHandle = new HcrTunnelEngine(appContext, onCoreStatus).connectWithSocks(profile);
            try {
                status("[HCR] " + AppText.get(R.string.tm_hcr, hcrHandle.getSocksPort()));
                String config = StableXrayConfigFactory.INSTANCE.build(profile, hcrHandle.getSocksPort(), preferences);
                return startCore(profile, config, tunFd, hcrHandle, null, preferences);
            } catch (Throwable error) {
                xrayEngine.stop();
                hcrHandle.close();
                status("[ERROR] " + AppText.get(R.string.tm_26, shortMessage(error, 180)));
                throw rethrow(error);
            }
        }
        if (profile.getSelectedMode() == ConnectionMode.BHTTP) {
            prepareSshRuntime(profile);
            BhttpTunnelHandle bhttpHandle = new BhttpTunnelEngine(appContext, onCoreStatus).connectWithSocks(profile);
            try {
                status("[BHTTP] " + AppText.get(R.string.tm_bhttp, bhttpHandle.getSocksPort()));
                String config = StableXrayConfigFactory.INSTANCE.build(profile, bhttpHandle.getSocksPort(), preferences);
                return startCore(profile, config, tunFd, bhttpHandle, null, preferences);
            } catch (Throwable error) {
                xrayEngine.stop();
                bhttpHandle.close();
                status("[ERROR] " + AppText.get(R.string.tm_26, shortMessage(error, 180)));
                throw rethrow(error);
            }
        }
        if (profile.getSelectedMode() == ConnectionMode.NAIVE) {
            NaiveTunnelProcess naive = NaiveTunnelProcess.start(appContext, profile);
            try {
                status("[NAIVE] " + AppText.get(R.string.tm_naive, naive.port));
                String config = StableXrayConfigFactory.INSTANCE.build(profile, naive.port, preferences);
                return startCore(profile, config, tunFd, null, null, null, naive, preferences);
            } catch (Throwable error) {
                xrayEngine.stop();
                naive.close();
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
        return startCore(profile, config, tunFd, sshHandle, dnsTransport, singbox, null, preferences);
    }

    private TunnelRuntime startCore(VpnProfile profile, String config, int tunFd, SshTunnelHandle sshHandle,
                                    DnsTunnelProcess dnsTransport, SingboxTunnelProcess singbox,
                                    NaiveTunnelProcess naive, NetworkPreferences preferences) {
        status("[XRAY] " + StableXrayConfigFactory.INSTANCE.summary(profile, preferences));
        status(preferences.getVpnDnsEnabled()
                ? "[DNS] " + preferences.getDnsMode().getLabel() + " · " + String.join(", ", preferences.dnsServers())
                : "[DNS] " + AppText.get(R.string.tm_28));
        status("[ROUTING] " + AppText.get(R.string.tm_29));
        xrayEngine.start(config, tunFd);
        status("[TUN] " + AppText.get(R.string.tm_30));
        status("[NETWORK] " + AppText.get(R.string.tm_31));
        return new TunnelRuntime(profile.getSelectedMode(), sshHandle, dnsTransport, null, singbox, naive);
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

    /** Parses and validates the FastDNS options of a profile. */
    private FastDnsOptions parseFastDns(VpnProfile profile) {
        FastDnsOptions options = FastDnsOptions.Companion.parse(profile.getPayload());
        Integer error = options.validationError();
        if (error != null) throw new IllegalArgumentException(AppText.get(error));
        return options;
    }

    /** Parses the .ovpn text of a profile, as a profile error (not a crash). */
    private OvpnConfig parseOvpn(VpnProfile profile) {
        try {
            return OvpnConfig.parse(profile.getPayload());
        } catch (OvpnException error) {
            throw new IllegalArgumentException(error.getMessage(), error);
        }
    }

    /** First remote of an OpenVPN profile; local chains only carry TCP. */
    private OvpnConfig.Remote firstTcpRemote(OvpnConfig config, int errorRes) {
        OvpnConfig.Remote remote = config.remotes.get(0);
        if (!remote.tcp) throw new IllegalStateException(AppText.get(errorRes));
        return remote;
    }

    /** Parses .ovpn text, as a profile error (not a crash). */
    private OvpnConfig parseOvpnText(String text) {
        try {
            return OvpnConfig.parse(text);
        } catch (OvpnException error) {
            throw new IllegalArgumentException(error.getMessage(), error);
        }
    }

    /** Binds an ephemeral loopback port, then releases it for the chain to claim. */
    private int reserveLocalPort() {
        try (ServerSocket socket = new ServerSocket()) {
            socket.setReuseAddress(true);
            socket.bind(new InetSocketAddress("127.0.0.1", 0));
            return socket.getLocalPort();
        } catch (IOException error) {
            throw new IllegalStateException(AppText.get(R.string.tm_openvpn_ssh_port), error);
        }
    }

    private void forwardSshPort(SshTunnelHandle handle, int localPort, String host, int port) {
        try {
            handle.getSession().setPortForwardingL(localPort, host, port);
        } catch (JSchException error) {
            throw new IllegalStateException(AppText.get(R.string.tm_openvpn_ssh_forward, host, port), error);
        }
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
                && runtime.hasLiveDnsTransport() && runtime.hasLiveSingbox() && runtime.hasLiveNaive();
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
