package com.ghostnexora.vpn.tunnel.openvpn;

import java.util.Arrays;

/**
 * Text of the OpenVPN client. The core has no Android dependency, so messages
 * are referenced by resource key; the app installs a resolver that reads the
 * localized strings. Without a resolver (unit tests) the key is returned.
 */
public final class OvpnText {
    @FunctionalInterface
    public interface Resolver {
        String text(String key, Object... args);
    }

    private static volatile Resolver resolver;

    private OvpnText() {
    }

    public static void install(Resolver value) {
        resolver = value;
    }

    static String get(String key, Object... args) {
        Resolver current = resolver;
        if (current != null) {
            try {
                return current.text(key, args);
            } catch (RuntimeException ignored) {
                // fall back to the key
            }
        }
        return args.length == 0 ? key : key + " " + Arrays.toString(args);
    }
}
