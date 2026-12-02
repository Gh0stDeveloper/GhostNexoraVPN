package com.ghostnexora.vpn.tunnel;

import java.net.DatagramSocket;
import java.net.Socket;
import java.util.concurrent.atomic.AtomicReference;

/**
 * Process-local bridge between android.net.VpnService.protect(Socket) and the
 * transport code running in the private :vpn process.
 *
 * The protector is installed by GhostVpnService before any outbound transport
 * starts. A missing or rejected protector fails closed so a transport socket
 * can never recurse into the VPN TUN.
 */
public final class OutboundSocketProtection {
    @FunctionalInterface
    public interface Protector {
        boolean protect(Socket socket);
    }

    @FunctionalInterface
    public interface DatagramProtector {
        boolean protect(DatagramSocket socket);
    }

    private static final AtomicReference<Protector> PROTECTOR = new AtomicReference<>();
    private static final AtomicReference<DatagramProtector> DATAGRAM_PROTECTOR = new AtomicReference<>();

    public static void installDatagram(DatagramProtector protector) {
        if (protector == null) {
            throw new IllegalArgumentException("protector == null");
        }
        DATAGRAM_PROTECTOR.set(protector);
    }

    public static boolean protect(DatagramSocket socket) {
        DatagramProtector protector = DATAGRAM_PROTECTOR.get();
        return protector != null && socket != null && protector.protect(socket);
    }

    private OutboundSocketProtection() {
    }

    public static void install(Protector protector) {
        if (protector == null) {
            throw new IllegalArgumentException("protector == null");
        }
        PROTECTOR.set(protector);
    }

    public static void clear() {
        PROTECTOR.set(null);
        DATAGRAM_PROTECTOR.set(null);
    }

    public static boolean protect(Socket socket) {
        Protector protector = PROTECTOR.get();
        return protector != null && socket != null && protector.protect(socket);
    }
}
