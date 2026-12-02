package com.ghostnexora.vpn.tunnel.openvpn;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.Socket;
import java.net.SocketTimeoutException;
import java.nio.charset.StandardCharsets;
import java.util.Base64;
import java.util.List;
import java.util.Locale;

/**
 * Opens the TCP stream to an OpenVPN remote, optionally through an HTTP
 * CONNECT or SOCKS5 proxy and/or after sending a custom HTTP payload, as used
 * by injector-style profiles.
 */
public final class OvpnProxy {
    private static final int MAX_HEADER = 16 * 1024;

    /** Renders the custom payload for the given OpenVPN remote. */
    public interface PayloadSource {
        List<Step> render(String host, int port);
    }

    /** One payload action: bytes to send, or a pause. */
    public static final class Step {
        public final byte[] data;
        public final long delayMs;

        public Step(byte[] data, long delayMs) {
            this.data = data;
            this.delayMs = delayMs;
        }
    }

    interface Status {
        void report(String message);
    }

    private OvpnProxy() {
    }

    static Socket open(OvpnSession.SocketFactory sockets, OvpnConfig.Remote remote, OvpnConfig.Proxy proxy,
                       PayloadSource payload, int timeoutMs, Status status) throws IOException {
        Socket socket;
        if (proxy != null) {
            status.report("[PROXY] " + (proxy.http ? "HTTP" : "SOCKS5") + " " + proxy.host + ":" + proxy.port
                    + " → " + remote.host + ":" + remote.port);
            socket = sockets.tcp(proxy.host, proxy.port, timeoutMs);
        } else {
            socket = sockets.tcp(remote.host, remote.port, timeoutMs);
        }
        try {
            if (payload != null) {
                sendPayload(socket, payload.render(remote.host, remote.port), status);
            } else if (proxy != null && proxy.http) {
                httpConnect(socket, remote, proxy);
                status.report("[PROXY] Túnel HTTP CONNECT aceptado");
            } else if (proxy != null) {
                socks5(socket, remote, proxy);
                status.report("[PROXY] Túnel SOCKS5 aceptado");
            }
            return socket;
        } catch (IOException | RuntimeException error) {
            try {
                socket.close();
            } catch (IOException ignored) {
                // closing a failed socket
            }
            throw error;
        }
    }

    private static void sendPayload(Socket socket, List<Step> steps, Status status) throws IOException {
        OutputStream output = socket.getOutputStream();
        StringBuilder rendered = new StringBuilder();
        int segments = 0;
        for (Step step : steps) {
            if (step.data != null && step.data.length > 0) {
                output.write(step.data);
                output.flush();
                rendered.append(new String(step.data, StandardCharsets.ISO_8859_1));
                segments++;
            } else if (step.delayMs > 0) {
                try {
                    Thread.sleep(step.delayMs);
                } catch (InterruptedException interrupted) {
                    Thread.currentThread().interrupt();
                    throw new IOException("Payload interrumpido", interrupted);
                }
            }
        }
        status.report("[PAYLOAD] " + segments + " segmento(s) enviado(s) · contenido protegido");
        if (!looksLikeHttp(rendered.toString())) return;
        String response = readHeader(socket, 10_000);
        if (response == null) {
            status.report("[PAYLOAD] Sin respuesta HTTP inmediata · se continúa con OpenVPN");
            return;
        }
        int code = statusCode(response);
        if ((code < 200 || code > 299) && code != 101) {
            throw new IOException("El servidor rechazó el payload: " + firstLine(response));
        }
        status.report("[PAYLOAD] Respuesta aceptada · HTTP " + code);
    }

    private static void httpConnect(Socket socket, OvpnConfig.Remote remote, OvpnConfig.Proxy proxy) throws IOException {
        String target = (remote.host.contains(":") ? "[" + remote.host + "]" : remote.host) + ":" + remote.port;
        StringBuilder request = new StringBuilder()
                .append("CONNECT ").append(target).append(" HTTP/").append(proxy.httpVersion).append("\r\n")
                .append("Host: ").append(target).append("\r\n");
        if (proxy.userAgent != null) request.append("User-Agent: ").append(proxy.userAgent).append("\r\n");
        if (proxy.username != null) {
            String credentials = proxy.username + ":" + (proxy.password != null ? proxy.password : "");
            request.append("Proxy-Authorization: Basic ")
                    .append(Base64.getEncoder().encodeToString(credentials.getBytes(StandardCharsets.UTF_8)))
                    .append("\r\n");
        }
        for (String header : proxy.headers) request.append(header).append("\r\n");
        request.append("\r\n");
        OutputStream output = socket.getOutputStream();
        output.write(request.toString().getBytes(StandardCharsets.ISO_8859_1));
        output.flush();
        String response = readHeader(socket, 15_000);
        if (response == null) throw new IOException("El proxy no respondió a CONNECT");
        int code = statusCode(response);
        if (code == 407) throw new IOException("El proxy requiere autenticación (407)");
        if (code < 200 || code > 299) throw new IOException("El proxy rechazó CONNECT: " + firstLine(response));
    }

    private static void socks5(Socket socket, OvpnConfig.Remote remote, OvpnConfig.Proxy proxy) throws IOException {
        OutputStream output = socket.getOutputStream();
        InputStream input = socket.getInputStream();
        boolean credentials = proxy.username != null;
        output.write(credentials ? new byte[]{5, 2, 0, 2} : new byte[]{5, 1, 0});
        output.flush();
        byte[] choice = readExactly(input, 2);
        if (choice[0] != 5) throw new IOException("Respuesta SOCKS5 inválida");
        if ((choice[1] & 0xFF) == 2 && credentials) {
            byte[] user = proxy.username.getBytes(StandardCharsets.UTF_8);
            byte[] pass = (proxy.password != null ? proxy.password : "").getBytes(StandardCharsets.UTF_8);
            ByteArrayOutputStream auth = new ByteArrayOutputStream();
            auth.write(1);
            auth.write(user.length);
            auth.write(user, 0, user.length);
            auth.write(pass.length);
            auth.write(pass, 0, pass.length);
            output.write(auth.toByteArray());
            output.flush();
            byte[] result = readExactly(input, 2);
            if (result[1] != 0) throw new IOException("El proxy SOCKS5 rechazó las credenciales");
        } else if ((choice[1] & 0xFF) != 0) {
            throw new IOException("El proxy SOCKS5 no acepta el método de autenticación");
        }
        byte[] host = remote.host.getBytes(StandardCharsets.US_ASCII);
        ByteArrayOutputStream request = new ByteArrayOutputStream();
        request.write(new byte[]{5, 1, 0, 3}, 0, 4);
        request.write(host.length);
        request.write(host, 0, host.length);
        request.write(remote.port >> 8);
        request.write(remote.port & 0xFF);
        output.write(request.toByteArray());
        output.flush();
        byte[] reply = readExactly(input, 4);
        if (reply[1] != 0) throw new IOException("El proxy SOCKS5 rechazó la conexión (código " + (reply[1] & 0xFF) + ")");
        int addressLength;
        switch (reply[3] & 0xFF) {
            case 1: addressLength = 4; break;
            case 4: addressLength = 16; break;
            case 3: addressLength = input.read(); break;
            default: throw new IOException("Respuesta SOCKS5 inválida");
        }
        if (addressLength < 0) throw new IOException("Respuesta SOCKS5 incompleta");
        readExactly(input, addressLength + 2);
    }

    /** Reads an HTTP header byte by byte so no OpenVPN data is consumed; null when nothing arrives. */
    private static String readHeader(Socket socket, int timeoutMs) throws IOException {
        int previousTimeout = socket.getSoTimeout();
        socket.setSoTimeout(timeoutMs);
        InputStream input = socket.getInputStream();
        ByteArrayOutputStream header = new ByteArrayOutputStream();
        try {
            int a = -1;
            int b = -1;
            int c = -1;
            while (header.size() < MAX_HEADER) {
                int value = input.read();
                if (value < 0) throw new IOException("El servidor cerró la conexión durante el payload");
                header.write(value);
                if ((c == '\r' && b == '\n' && a == '\r' && value == '\n') || (a == '\n' && value == '\n')) break;
                c = b;
                b = a;
                a = value;
            }
        } catch (SocketTimeoutException timeout) {
            if (header.size() == 0) return null;
            throw new IOException("Respuesta HTTP incompleta");
        } finally {
            socket.setSoTimeout(previousTimeout);
        }
        return new String(header.toByteArray(), StandardCharsets.ISO_8859_1);
    }

    private static byte[] readExactly(InputStream input, int length) throws IOException {
        byte[] data = new byte[length];
        int offset = 0;
        while (offset < length) {
            int count = input.read(data, offset, length - offset);
            if (count < 0) throw new IOException("El proxy cerró la conexión");
            offset += count;
        }
        return data;
    }

    static boolean looksLikeHttp(String payload) {
        String trimmed = payload.trim().toUpperCase(Locale.US);
        for (String method : new String[]{"CONNECT ", "GET ", "POST ", "HEAD ", "PUT ", "OPTIONS ", "PATCH ", "DELETE "}) {
            if (trimmed.startsWith(method)) return true;
        }
        return false;
    }

    private static String firstLine(String response) {
        int end = response.indexOf('\n');
        return (end >= 0 ? response.substring(0, end) : response).trim();
    }

    private static int statusCode(String response) {
        String line = firstLine(response);
        if (!line.toUpperCase(Locale.US).startsWith("HTTP/")) return -1;
        String[] parts = line.split("\\s+");
        if (parts.length < 2) return -1;
        try {
            return Integer.parseInt(parts[1]);
        } catch (NumberFormatException error) {
            return -1;
        }
    }
}
