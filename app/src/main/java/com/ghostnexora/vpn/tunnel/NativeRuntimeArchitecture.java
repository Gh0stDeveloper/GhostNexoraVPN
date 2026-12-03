package com.ghostnexora.vpn.tunnel;

import com.ghostnexora.vpn.util.AppText;
import com.ghostnexora.vpn.R;

import com.ghostnexora.vpn.data.model.ConnectionMode;

import java.util.ArrayList;
import java.util.List;

/** Authoritative description of the executable VPN data plane bundled by the app. */
public final class NativeRuntimeArchitecture {
    private static final String XRAY_TUN = "AndroidLibXrayLite · Xray TUN nativo";

    private NativeRuntimeArchitecture() {
    }

    public static NativeRuntimePlan plan(ConnectionMode mode) {
        if (mode == null) throw new IllegalArgumentException("mode == null");
        if (mode == ConnectionMode.OPENVPN) {
            return new NativeRuntimePlan("Android TUN · IPv4/IPv6 NAT", "Nexora OpenVPN client (Java)", null, true, true,
                    AppText.get(R.string.rt_03));
        }
        if (mode == ConnectionMode.SSH_SLOWDNS) {
            return new NativeRuntimePlan(XRAY_TUN, "JSch SSH + SlowDNS", "DNSTT local → SSH → SOCKS5", true, true,
                    AppText.get(R.string.rt_06));
        }
        if (mode == ConnectionMode.WIREGUARD) {
            return new NativeRuntimePlan(XRAY_TUN, "Xray WireGuard", null, true, true,
                    AppText.get(R.string.rt_08));
        }
        if (mode.isSsh()) {
            return new NativeRuntimePlan(XRAY_TUN, "JSch SSH", "127.0.0.1 SOCKS5 → SSH direct-tcpip", true, true,
                    AppText.get(R.string.rt_11));
        }
        if (mode == ConnectionMode.DNSTT) {
            return new NativeRuntimePlan(XRAY_TUN, "Xray + DNSTT", "TCP local", true, false,
                    AppText.get(R.string.rt_13));
        }
        if (mode == ConnectionMode.V2RAY) {
            return new NativeRuntimePlan(XRAY_TUN, "Xray VLESS/VMess", null, true, true,
                    AppText.get(R.string.rt_15));
        }
        if (mode.isTlsProxy()) {
            return new NativeRuntimePlan(XRAY_TUN, mode.getLabel(), null, true, false,
                    AppText.get(R.string.rt_16));
        }
        if (mode == ConnectionMode.SHADOWSOCKS) {
            return new NativeRuntimePlan(XRAY_TUN, "Xray Shadowsocks", null, true, true,
                    AppText.get(R.string.rt_18));
        }
        if (mode == ConnectionMode.TROJAN) {
            return new NativeRuntimePlan(XRAY_TUN, "Xray Trojan/TLS", null, true, true,
                    AppText.get(R.string.rt_20));
        }
        if (mode == ConnectionMode.UDP) {
            return new NativeRuntimePlan(XRAY_TUN, "Xray Hysteria2/QUIC", null, true, true,
                    AppText.get(R.string.rt_22));
        }
        if (mode == ConnectionMode.TUIC) {
            return new NativeRuntimePlan(XRAY_TUN, "sing-box TUIC/QUIC", "127.0.0.1 SOCKS5 → sing-box", true, true,
                    AppText.get(R.string.rt_tuic));
        }
        throw new IllegalArgumentException(AppText.get(R.string.rt_23, mode.getLabel()));
    }

    public static String statusLine(ConnectionMode mode) {
        NativeRuntimePlan plan = plan(mode);
        List<String> traffic = new ArrayList<>(2);
        if (plan.isCarriesTcp()) traffic.add("TCP");
        if (plan.isCarriesUdp()) traffic.add("UDP");
        String hop = plan.getLocalHop() != null ? " · " + plan.getLocalHop() : "";
        return plan.getTunAdapter() + " → " + plan.getProtocolCore() + hop + " · " + String.join("/", traffic);
    }
}

final class NativeRuntimePlan {
    private final String tunAdapter;
    private final String protocolCore;
    private final String localHop;
    private final boolean carriesTcp;
    private final boolean carriesUdp;
    private final String limitations;

    NativeRuntimePlan(String tunAdapter, String protocolCore, String localHop, boolean carriesTcp, boolean carriesUdp, String limitations) {
        this.tunAdapter = tunAdapter;
        this.protocolCore = protocolCore;
        this.localHop = localHop;
        this.carriesTcp = carriesTcp;
        this.carriesUdp = carriesUdp;
        this.limitations = limitations;
    }

    public String getTunAdapter() { return tunAdapter; }
    public String getProtocolCore() { return protocolCore; }
    public String getLocalHop() { return localHop; }
    public boolean isCarriesTcp() { return carriesTcp; }
    public boolean isCarriesUdp() { return carriesUdp; }
    public String getLimitations() { return limitations; }
}
