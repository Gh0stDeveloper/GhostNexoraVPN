package com.ghostnexora.vpn.tunnel;

import com.ghostnexora.vpn.R;
import com.ghostnexora.vpn.tunnel.openvpn.OvpnText;
import com.ghostnexora.vpn.util.AppText;

/**
 * Maps the message keys of the OpenVPN core to string resources. Explicit
 * references keep the strings when release builds shrink resources.
 */
public final class OpenVpnStrings {
    private OpenVpnStrings() {
    }

    /** Installs the resolver used by {@link OvpnText}. */
    public static void install() {
        OvpnText.install((key, args) -> {
            int id = id(key);
            if (id == 0) throw new IllegalArgumentException(key);
            return AppText.get(id, args);
        });
    }

    static int id(String key) {
        switch (key) {
            case "ov_config_02": return R.string.ov_config_02;
            case "ov_config_03": return R.string.ov_config_03;
            case "ov_config_04": return R.string.ov_config_04;
            case "ov_config_05": return R.string.ov_config_05;
            case "ov_config_06": return R.string.ov_config_06;
            case "ov_config_07": return R.string.ov_config_07;
            case "ov_config_08": return R.string.ov_config_08;
            case "ov_config_09": return R.string.ov_config_09;
            case "ov_config_10": return R.string.ov_config_10;
            case "ov_config_12": return R.string.ov_config_12;
            case "ov_config_13": return R.string.ov_config_13;
            case "ov_config_14": return R.string.ov_config_14;
            case "ov_config_15": return R.string.ov_config_15;
            case "ov_config_16": return R.string.ov_config_16;
            case "ov_config_17": return R.string.ov_config_17;
            case "ov_config_18": return R.string.ov_config_18;
            case "ov_config_19": return R.string.ov_config_19;
            case "ov_config_20": return R.string.ov_config_20;
            case "ov_config_21": return R.string.ov_config_21;
            case "ov_config_22": return R.string.ov_config_22;
            case "ov_config_23": return R.string.ov_config_23;
            case "ov_config_24": return R.string.ov_config_24;
            case "ov_config_25": return R.string.ov_config_25;
            case "ov_config_26": return R.string.ov_config_26;
            case "ov_config_27": return R.string.ov_config_27;
            case "ov_config_28": return R.string.ov_config_28;
            case "ov_controlwrapper_01": return R.string.ov_controlwrapper_01;
            case "ov_credentials_01": return R.string.ov_credentials_01;
            case "ov_credentials_02": return R.string.ov_credentials_02;
            case "ov_credentials_03": return R.string.ov_credentials_03;
            case "ov_credentials_04": return R.string.ov_credentials_04;
            case "ov_credentials_05": return R.string.ov_credentials_05;
            case "ov_credentials_09": return R.string.ov_credentials_09;
            case "ov_credentials_10": return R.string.ov_credentials_10;
            case "ov_credentials_11": return R.string.ov_credentials_11;
            case "ov_credentials_12": return R.string.ov_credentials_12;
            case "ov_credentials_13": return R.string.ov_credentials_13;
            case "ov_credentials_14": return R.string.ov_credentials_14;
            case "ov_credentials_15": return R.string.ov_credentials_15;
            case "ov_datacipher_01": return R.string.ov_datacipher_01;
            case "ov_datacipher_02": return R.string.ov_datacipher_02;
            case "ov_datacipher_03": return R.string.ov_datacipher_03;
            case "ov_keymethod_01": return R.string.ov_keymethod_01;
            case "ov_keymethod_02": return R.string.ov_keymethod_02;
            case "ov_proxy_01": return R.string.ov_proxy_01;
            case "ov_proxy_02": return R.string.ov_proxy_02;
            case "ov_proxy_03": return R.string.ov_proxy_03;
            case "ov_proxy_04": return R.string.ov_proxy_04;
            case "ov_proxy_05": return R.string.ov_proxy_05;
            case "ov_proxy_06": return R.string.ov_proxy_06;
            case "ov_proxy_07": return R.string.ov_proxy_07;
            case "ov_proxy_09": return R.string.ov_proxy_09;
            case "ov_proxy_10": return R.string.ov_proxy_10;
            case "ov_proxy_11": return R.string.ov_proxy_11;
            case "ov_proxy_12": return R.string.ov_proxy_12;
            case "ov_proxy_13": return R.string.ov_proxy_13;
            case "ov_proxy_14": return R.string.ov_proxy_14;
            case "ov_proxy_15": return R.string.ov_proxy_15;
            case "ov_proxy_17": return R.string.ov_proxy_17;
            case "ov_proxy_18": return R.string.ov_proxy_18;
            case "ov_proxy_19": return R.string.ov_proxy_19;
            case "ov_proxy_20": return R.string.ov_proxy_20;
            case "ov_session_01": return R.string.ov_session_01;
            case "ov_session_02": return R.string.ov_session_02;
            case "ov_session_03": return R.string.ov_session_03;
            case "ov_session_04": return R.string.ov_session_04;
            case "ov_session_05": return R.string.ov_session_05;
            case "ov_session_06": return R.string.ov_session_06;
            case "ov_session_07": return R.string.ov_session_07;
            case "ov_session_08": return R.string.ov_session_08;
            case "ov_session_09": return R.string.ov_session_09;
            case "ov_session_10": return R.string.ov_session_10;
            case "ov_session_11": return R.string.ov_session_11;
            case "ov_session_12": return R.string.ov_session_12;
            case "ov_session_13": return R.string.ov_session_13;
            case "ov_session_14": return R.string.ov_session_14;
            case "ov_session_15": return R.string.ov_session_15;
            case "ov_session_16": return R.string.ov_session_16;
            case "ov_session_17": return R.string.ov_session_17;
            case "ov_session_18": return R.string.ov_session_18;
            case "ov_session_19": return R.string.ov_session_19;
            case "ov_session_20": return R.string.ov_session_20;
            case "ov_session_21": return R.string.ov_session_21;
            case "ov_session_22": return R.string.ov_session_22;
            case "ov_session_23": return R.string.ov_session_23;
            case "ov_session_24": return R.string.ov_session_24;
            case "ov_session_25": return R.string.ov_session_25;
            case "ov_session_26": return R.string.ov_session_26;
            case "ov_session_27": return R.string.ov_session_27;
            case "ov_session_28": return R.string.ov_session_28;
            case "ov_session_29": return R.string.ov_session_29;
            case "ov_session_30": return R.string.ov_session_30;
            case "ov_session_31": return R.string.ov_session_31;
            case "ov_statickey_01": return R.string.ov_statickey_01;
            case "ov_statickey_02": return R.string.ov_statickey_02;
            case "ov_statickey_03": return R.string.ov_statickey_03;
            case "ov_statickey_04": return R.string.ov_statickey_04;
            case "ov_tls_01": return R.string.ov_tls_01;
            case "ov_tls_02": return R.string.ov_tls_02;
            case "ovpn_connecting": return R.string.ovpn_connecting;
            case "ovpn_err_external_file": return R.string.ovpn_err_external_file;
            case "ovpn_server_info": return R.string.ovpn_server_info;
            case "ovpn_summary_no_wrapper": return R.string.ovpn_summary_no_wrapper;
            default: return 0;
        }
    }
}
