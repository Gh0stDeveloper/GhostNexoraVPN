package com.ghostnexora.vpn.tunnel;

import com.ghostnexora.vpn.data.model.ConnectionMode;
import com.jcraft.jsch.Session;

/** Public handle owned by GhostVpnService for one active Java tunnel runtime. */
public final class TunnelRuntime {
    private final ConnectionMode mode;
    private final SshTunnelHandle sshHandle;
    private final DnsTunnelProcess dnsTransport;
    private final OpenVpnTunnel openVpn;
    private final SingboxTunnelProcess singbox;
    private final NaiveTunnelProcess naive;

    TunnelRuntime(ConnectionMode mode, SshTunnelHandle sshHandle) {
        this(mode, sshHandle, null);
    }

    TunnelRuntime(ConnectionMode mode, SshTunnelHandle sshHandle, DnsTunnelProcess dnsTransport) {
        this(mode, sshHandle, dnsTransport, null);
    }

    TunnelRuntime(ConnectionMode mode, SshTunnelHandle sshHandle, DnsTunnelProcess dnsTransport, OpenVpnTunnel openVpn) {
        this(mode, sshHandle, dnsTransport, openVpn, null);
    }

    TunnelRuntime(ConnectionMode mode, SshTunnelHandle sshHandle, DnsTunnelProcess dnsTransport,
                  OpenVpnTunnel openVpn, SingboxTunnelProcess singbox) {
        this(mode, sshHandle, dnsTransport, openVpn, singbox, null);
    }

    TunnelRuntime(ConnectionMode mode, SshTunnelHandle sshHandle, DnsTunnelProcess dnsTransport,
                  OpenVpnTunnel openVpn, SingboxTunnelProcess singbox, NaiveTunnelProcess naive) {
        this.openVpn = openVpn;
        this.mode = mode;
        this.dnsTransport = dnsTransport;
        this.sshHandle = sshHandle;
        this.singbox = singbox;
        this.naive = naive;
    }

    public ConnectionMode getMode() { return mode; }

    SshTunnelHandle sshHandle() { return sshHandle; }

    OpenVpnTunnel openVpn() { return openVpn; }

    public boolean hasConnectedSshSession() {
        if (sshHandle == null) return true;
        Session session = sshHandle.getSession();
        return session != null && session.isConnected();
    }

    boolean hasLiveDnsTransport() {
        return dnsTransport == null || dnsTransport.isAlive();
    }

    boolean hasLiveSingbox() {
        return singbox == null || singbox.isAlive();
    }

    boolean hasLiveNaive() {
        return naive == null || naive.isAlive();
    }

    void closeTransport() {
        if (sshHandle != null) sshHandle.close();
        if (dnsTransport != null) dnsTransport.close();
        if (openVpn != null) openVpn.close();
        if (singbox != null) singbox.close();
        if (naive != null) naive.close();
    }
}
