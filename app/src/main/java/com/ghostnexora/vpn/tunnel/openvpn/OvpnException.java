package com.ghostnexora.vpn.tunnel.openvpn;

/** OpenVPN failure with a message that can be shown to the user. */
public class OvpnException extends Exception {
    public OvpnException(String message) {
        super(message);
    }

    public OvpnException(String message, Throwable cause) {
        super(message, cause);
    }
}
