package com.ghostnexora.vpn.tunnel.openvpn;

import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * Parsed client configuration in the OpenVPN {@code .ovpn} format.
 *
 * <p>Only self-contained profiles are accepted: certificates and keys must be
 * embedded as inline blocks, because the app cannot read files referenced by
 * path. Options that the client does not implement yet fail with a clear
 * message instead of producing a tunnel that silently does not work.</p>
 */
public final class OvpnConfig {
    /** Data packet compression framing negotiated with the server. */
    public enum Compression { NONE, LZO, V1, V2 }

    /** HTTP CONNECT or SOCKS5 proxy used to reach a TCP remote. */
    public static final class Proxy {
        public final boolean http;
        public final String host;
        public final int port;
        public final List<String> headers;
        public final String httpVersion;
        public final String userAgent;
        public final String username;
        public final String password;

        public Proxy(boolean http, String host, int port, List<String> headers, String httpVersion,
                     String userAgent, String username, String password) {
            this.http = http;
            this.host = host;
            this.port = port;
            this.headers = headers == null ? Collections.<String>emptyList() : Collections.unmodifiableList(headers);
            this.httpVersion = httpVersion == null ? "1.0" : httpVersion;
            this.userAgent = userAgent;
            this.username = username;
            this.password = password;
        }
    }

    public static final class Remote {
        public final String host;
        public final int port;
        public final boolean tcp;

        Remote(String host, int port, boolean tcp) {
            this.host = host;
            this.port = port;
            this.tcp = tcp;
        }

        @Override
        public String toString() {
            return host + ":" + port + "/" + (tcp ? "tcp" : "udp");
        }
    }

    public final List<Remote> remotes;
    public final boolean remoteRandom;
    public final String ca;
    public final String cert;
    public final String key;
    public final String extraCerts;
    public final byte[] pkcs12;
    public final byte[] tlsAuthKey;
    /** -1 = bidirectional, 0 or 1 = key-direction. */
    public final int keyDirection;
    public final byte[] tlsCryptKey;
    /** tls-crypt-v2 client key (Kc, 256 bytes) and its wrapped copy (WKc) sent to the server. */
    public final byte[] tlsCryptV2Key;
    public final byte[] tlsCryptV2Wkc;
    /** Upstream proxy declared in the profile (http-proxy / socks-proxy), or null. */
    public final Proxy proxy;
    public final String authDigest;
    public final List<String> dataCiphers;
    public final String cipher;
    public final boolean authUserPass;
    public final String inlineUsername;
    public final String inlinePassword;
    public final Compression compression;
    public final boolean remoteCertTlsServer;
    public final String verifyX509Name;
    public final String verifyX509Type;
    /** Explicit SNI host from the app-only {@code tls-sni} directive, or null. */
    public final String sniHost;
    public final int renegSeconds;
    public final int pingSeconds;
    public final int pingRestartSeconds;
    public final List<String> warnings;

    private OvpnConfig(Builder b) {
        remotes = Collections.unmodifiableList(b.remotes);
        remoteRandom = b.remoteRandom;
        ca = b.inline.get("ca");
        cert = b.inline.get("cert");
        key = b.inline.get("key");
        extraCerts = b.inline.get("extra-certs");
        pkcs12 = b.pkcs12;
        tlsAuthKey = b.tlsAuthKey;
        keyDirection = b.keyDirection;
        tlsCryptKey = b.tlsCryptKey;
        tlsCryptV2Key = b.tlsCryptV2Key;
        tlsCryptV2Wkc = b.tlsCryptV2Wkc;
        proxy = b.proxyHost == null ? null : new Proxy(b.proxyHttp, b.proxyHost, b.proxyPort,
                b.proxyHeaders, b.proxyVersion, b.proxyAgent, b.proxyUser, b.proxyPassword);
        authDigest = b.authDigest;
        dataCiphers = Collections.unmodifiableList(b.dataCiphers);
        cipher = b.cipher;
        authUserPass = b.authUserPass;
        inlineUsername = b.inlineUsername;
        inlinePassword = b.inlinePassword;
        compression = b.compression;
        remoteCertTlsServer = b.remoteCertTlsServer;
        verifyX509Name = b.verifyX509Name;
        verifyX509Type = b.verifyX509Type;
        sniHost = b.sniHost;
        renegSeconds = b.renegSeconds;
        pingSeconds = b.pingSeconds;
        pingRestartSeconds = b.pingRestartSeconds;
        warnings = Collections.unmodifiableList(b.warnings);
    }

    /** True when the profile authenticates with a client certificate. */
    public boolean hasClientCertificate() {
        return (cert != null && key != null) || pkcs12 != null;
    }

    /** Ciphers offered to the server, in preference order and restricted to supported AEAD ciphers. */
    public List<String> offeredCiphers() {
        List<String> result = new ArrayList<>();
        List<String> source = dataCiphers.isEmpty()
                ? java.util.Arrays.asList("AES-256-GCM", "AES-128-GCM", "CHACHA20-POLY1305")
                : dataCiphers;
        // Legacy CBC ciphers are only offered when the profile names them.
        for (String name : source) {
            if (OvpnDataCipher.isSupported(name) && !result.contains(name)) result.add(name);
        }
        if (cipher != null && OvpnDataCipher.isSupported(cipher) && !result.contains(cipher)) result.add(cipher);
        return result;
    }

    /**
     * SNI host for the TLS handshake of the control channel: the explicit
     * {@code tls-sni} directive first, then {@code verify-x509-name} when it
     * looks like a plain DNS name (a DN such as {@code /C=...} is not a host
     * name and is ignored). Null means the handshake sends no SNI.
     */
    public String effectiveSniHost() {
        if (sniHost != null && !sniHost.trim().isEmpty()) return sniHost.trim();
        if (verifyX509Name != null && isHostname(verifyX509Name.trim())) return verifyX509Name.trim();
        return null;
    }

    /** True for a plain DNS host name (no IP literal, DN or wildcard prefix). */
    static boolean isHostname(String value) {
        if (value == null || value.isEmpty() || value.length() > 253) return false;
        if (value.contains("/") || value.contains("=") || value.contains(",")
                || value.contains(":") || value.contains("*") || value.contains(" ")) return false;
        // An IPv4 literal is not a host name: SNI cannot carry it.
        if (value.matches("[0-9.]+")) return false;
        return value.matches("(?i)[a-z0-9](?:[a-z0-9-]{0,61}[a-z0-9])?(?:\\.[a-z0-9](?:[a-z0-9-]{0,61}[a-z0-9])?)*");
    }

    public String transportSummary() {
        Remote first = remotes.get(0);
        String wrap = tlsCryptV2Key != null ? "tls-crypt-v2" : tlsCryptKey != null ? "tls-crypt"
                : tlsAuthKey != null ? "tls-auth" : OvpnText.get("ovpn_summary_no_wrapper");
        String via = proxy == null ? "" : " · " + OvpnText.get(proxy.http ? "ovpn_summary_http_proxy" : "ovpn_summary_socks_proxy");
        String sni = effectiveSniHost();
        String sniPart = sni == null ? "" : " · SNI " + sni;
        return (first.tcp ? "TCP" : "UDP") + " · " + wrap + via + sniPart;
    }

    // ── Parsing ─────────────────────────────────────────────────────────

    /** Fast heuristic used by importers before a full parse. */
    public static boolean looksLikeOvpn(String text) {
        if (text == null) return false;
        String lower = text.toLowerCase(Locale.US);
        return (lower.contains("\nremote ") || lower.startsWith("remote ") || lower.contains("<connection>"))
                && (lower.contains("<ca>") || lower.contains("\nca ") || lower.contains("<pkcs12>")
                || lower.contains("\nclient") || lower.contains("dev tun"));
    }

    public static OvpnConfig parse(String text) throws OvpnException {
        if (text == null || text.trim().isEmpty()) throw new OvpnException(OvpnText.get("ov_config_02"));
        Builder b = new Builder();
        String[] lines = text.replace("\r", "").split("\n");
        String blockTag = null;
        StringBuilder block = null;
        boolean inConnection = false;
        boolean connectionTcp = false;
        int connectionPort = -1;
        for (String rawLine : lines) {
            String line = rawLine.trim();
            if (blockTag != null) {
                if (line.equalsIgnoreCase("</" + blockTag + ">")) {
                    b.inlineBlock(blockTag, block.toString());
                    blockTag = null;
                    block = null;
                } else {
                    block.append(rawLine).append('\n');
                }
                continue;
            }
            if (line.isEmpty() || line.startsWith("#") || line.startsWith(";")) continue;
            if (line.equalsIgnoreCase("<connection>")) {
                inConnection = true;
                connectionTcp = b.defaultTcp;
                connectionPort = b.defaultPort;
                continue;
            }
            if (line.equalsIgnoreCase("</connection>")) {
                inConnection = false;
                continue;
            }
            if (line.startsWith("<") && line.endsWith(">") && !line.startsWith("</")) {
                blockTag = line.substring(1, line.length() - 1).trim().toLowerCase(Locale.US);
                block = new StringBuilder();
                continue;
            }
            List<String> args = tokenize(line);
            if (args.isEmpty()) continue;
            String name = args.get(0).toLowerCase(Locale.US);
            if (name.startsWith("--")) name = name.substring(2);
            if (inConnection) {
                if (name.equals("proto")) {
                    connectionTcp = parseProto(arg(args, 1, "proto"));
                    continue;
                }
                if (name.equals("port") || name.equals("rport")) {
                    connectionPort = parsePort(arg(args, 1, name));
                    continue;
                }
                if (name.equals("remote")) {
                    b.addRemote(args, connectionTcp, connectionPort);
                    continue;
                }
            }
            b.directive(name, args);
        }
        if (blockTag != null) throw new OvpnException(OvpnText.get("ov_config_03", blockTag));
        return b.build();
    }

    private static List<String> tokenize(String line) {
        List<String> tokens = new ArrayList<>();
        StringBuilder current = new StringBuilder();
        boolean quoted = false;
        boolean any = false;
        for (int i = 0; i < line.length(); i++) {
            char c = line.charAt(i);
            if (c == '"') {
                quoted = !quoted;
                any = true;
            } else if (c == '\\' && quoted && i + 1 < line.length()) {
                current.append(line.charAt(++i));
            } else if (Character.isWhitespace(c) && !quoted) {
                if (any || current.length() > 0) tokens.add(current.toString());
                current.setLength(0);
                any = false;
            } else if ((c == '#' || c == ';') && !quoted && current.length() == 0 && !any) {
                break; // trailing comment
            } else {
                current.append(c);
            }
        }
        if (any || current.length() > 0) tokens.add(current.toString());
        return tokens;
    }

    private static String arg(List<String> args, int index, String directive) throws OvpnException {
        if (args.size() <= index) throw new OvpnException(OvpnText.get("ov_config_04", directive));
        return args.get(index);
    }

    private static int parsePort(String value) throws OvpnException {
        try {
            int port = Integer.parseInt(value);
            if (port >= 1 && port <= 65535) return port;
        } catch (NumberFormatException ignored) {
            // handled below
        }
        throw new OvpnException(OvpnText.get("ov_config_05", value));
    }

    private static boolean parseProto(String value) throws OvpnException {
        String proto = value.toLowerCase(Locale.US);
        if (proto.startsWith("udp")) return false;
        if (proto.equals("tcp") || proto.equals("tcp4") || proto.equals("tcp6")
                || proto.endsWith("-client")) return true;
        throw new OvpnException(OvpnText.get("ov_config_06", value));
    }

    private static final class Builder {
        final List<Remote> remotes = new ArrayList<>();
        final List<String[]> pendingRemotes = new ArrayList<>();
        final Map<String, String> inline = new LinkedHashMap<>();
        final List<String> warnings = new ArrayList<>();
        final List<String> dataCiphers = new ArrayList<>();
        boolean defaultTcp = false;
        int defaultPort = 1194;
        boolean remoteRandom;
        byte[] pkcs12;
        byte[] tlsAuthKey;
        int keyDirection = -1;
        byte[] tlsCryptKey;
        byte[] tlsCryptV2Key;
        byte[] tlsCryptV2Wkc;
        boolean tlsCryptV2Referenced;
        boolean proxyHttp;
        String proxyHost;
        int proxyPort;
        final List<String> proxyHeaders = new ArrayList<>();
        String proxyVersion;
        String proxyAgent;
        String proxyUser;
        String proxyPassword;
        String authDigest = "SHA1";
        String cipher;
        boolean authUserPass;
        String inlineUsername;
        String inlinePassword;
        Compression compression = Compression.NONE;
        boolean remoteCertTlsServer;
        String verifyX509Name;
        String verifyX509Type = "subject";
        String sniHost;
        int renegSeconds = 3600;
        int pingSeconds;
        int pingRestartSeconds;
        boolean tlsAuthReferenced;
        boolean tlsCryptReferenced;

        void addRemote(List<String> args, boolean tcp, int port) throws OvpnException {
            String host = arg(args, 1, "remote");
            int remotePort = args.size() > 2 ? parsePort(args.get(2)) : port;
            boolean remoteTcp = args.size() > 3 ? parseProto(args.get(3)) : tcp;
            remotes.add(new Remote(host, remotePort, remoteTcp));
        }

        void inlineBlock(String tag, String content) throws OvpnException {
            switch (tag) {
                case "ca":
                case "cert":
                case "key":
                case "extra-certs":
                    inline.put(tag, content);
                    break;
                case "tls-auth":
                    tlsAuthKey = OvpnStaticKey.parse(content);
                    break;
                case "tls-crypt":
                    tlsCryptKey = OvpnStaticKey.parse(content);
                    break;
                case "pkcs12":
                    try {
                        pkcs12 = java.util.Base64.getMimeDecoder().decode(content.trim());
                    } catch (IllegalArgumentException error) {
                        throw new OvpnException(OvpnText.get("ov_config_07"));
                    }
                    break;
                case "auth-user-pass": {
                    String[] parts = content.replace("\r", "").split("\n");
                    List<String> values = new ArrayList<>();
                    for (String part : parts) if (!part.trim().isEmpty()) values.add(part.trim());
                    authUserPass = true;
                    if (!values.isEmpty()) inlineUsername = values.get(0);
                    if (values.size() > 1) inlinePassword = values.get(1);
                    break;
                }
                case "tls-crypt-v2": {
                    byte[] decoded = OvpnStaticKey.parseTlsCryptV2Client(content);
                    tlsCryptV2Key = java.util.Arrays.copyOf(decoded, OvpnStaticKey.LENGTH);
                    tlsCryptV2Wkc = java.util.Arrays.copyOfRange(decoded, OvpnStaticKey.LENGTH, decoded.length);
                    break;
                }
                case "http-proxy-user-pass": {
                    String[] parts = content.replace("\r", "").trim().split("\n");
                    proxyUser = parts.length > 0 ? parts[0].trim() : null;
                    proxyPassword = parts.length > 1 ? parts[1].trim() : "";
                    break;
                }
                case "secret":
                    throw new OvpnException(OvpnText.get("ov_config_08"));
                case "dh":
                    break;
                default:
                    warnings.add("Bloque <" + tag + "> ignorado");
            }
        }

        void directive(String name, List<String> args) throws OvpnException {
            switch (name) {
                case "dev":
                case "dev-type": {
                    String dev = arg(args, 1, name).toLowerCase(Locale.US);
                    if (dev.startsWith("tap")) throw new OvpnException(OvpnText.get("ov_config_09"));
                    break;
                }
                case "proto":
                    defaultTcp = parseProto(arg(args, 1, name));
                    break;
                case "port":
                case "rport":
                    defaultPort = parsePort(arg(args, 1, name));
                    break;
                case "remote":
                    pendingRemotes.add(args.toArray(new String[0]));
                    break;
                case "remote-random":
                    remoteRandom = true;
                    break;
                case "ca":
                case "cert":
                case "key":
                case "extra-certs":
                case "pkcs12":
                    requireInline(name, args);
                    break;
                case "tls-auth":
                    requireInline(name, args);
                    tlsAuthReferenced = true;
                    if (args.size() > 2) keyDirection = parseDirection(args.get(2));
                    break;
                case "tls-crypt":
                    requireInline(name, args);
                    tlsCryptReferenced = true;
                    break;
                case "key-direction":
                    keyDirection = parseDirection(arg(args, 1, name));
                    break;
                case "cipher":
                    cipher = normalizeCipher(arg(args, 1, name));
                    break;
                case "data-ciphers":
                case "ncp-ciphers":
                    dataCiphers.clear();
                    for (String c : arg(args, 1, name).split(":")) {
                        if (!c.trim().isEmpty()) dataCiphers.add(normalizeCipher(c.trim()));
                    }
                    break;
                case "data-ciphers-fallback":
                    cipher = normalizeCipher(arg(args, 1, name));
                    break;
                case "auth":
                    authDigest = arg(args, 1, name).toUpperCase(Locale.US).replace("-", "");
                    break;
                case "auth-user-pass":
                    authUserPass = true;
                    if (args.size() > 1 && !args.get(1).equalsIgnoreCase("[inline]")) {
                        warnings.add(OvpnText.get("ov_config_10"));
                    }
                    break;
                case "comp-lzo":
                    compression = Compression.LZO;
                    break;
                case "compress": {
                    String algorithm = args.size() > 1 ? args.get(1).toLowerCase(Locale.US) : "";
                    if (algorithm.endsWith("-v2")) compression = Compression.V2;
                    else if (algorithm.equals("lzo")) compression = Compression.LZO;
                    else compression = Compression.V1;
                    break;
                }
                case "remote-cert-tls":
                    if (arg(args, 1, name).equalsIgnoreCase("server")) remoteCertTlsServer = true;
                    break;
                case "ns-cert-type":
                    if (arg(args, 1, name).equalsIgnoreCase("server")) remoteCertTlsServer = true;
                    break;
                case "verify-x509-name":
                    verifyX509Name = arg(args, 1, name);
                    if (args.size() > 2) verifyX509Type = args.get(2).toLowerCase(Locale.US);
                    break;
                case "tls-sni": {
                    // App-only directive (OpenVPN has no tls-sni): the host
                    // name sent as SNI in the control-channel TLS handshake.
                    String host = arg(args, 1, name);
                    if (!isHostname(host)) throw new OvpnException(OvpnText.get("ov_config_28", host));
                    sniHost = host;
                    break;
                }
                case "reneg-sec":
                    renegSeconds = parseNumber(arg(args, 1, name));
                    break;
                case "keepalive":
                    pingSeconds = parseNumber(arg(args, 1, name));
                    pingRestartSeconds = parseNumber(arg(args, 2, name));
                    break;
                case "ping":
                    pingSeconds = parseNumber(arg(args, 1, name));
                    break;
                case "ping-restart":
                    pingRestartSeconds = parseNumber(arg(args, 1, name));
                    break;
                case "secret":
                    throw new OvpnException(OvpnText.get("ov_config_08"));
                case "tls-crypt-v2":
                    requireInline(name, args);
                    tlsCryptV2Referenced = true;
                    break;
                case "http-proxy":
                case "socks-proxy":
                    proxyHttp = name.equals("http-proxy");
                    proxyHost = arg(args, 1, name);
                    proxyPort = args.size() > 2 ? parsePort(args.get(2)) : (proxyHttp ? 8080 : 1080);
                    if (args.size() > 3 && !args.get(3).equalsIgnoreCase("[inline]")
                            && !args.get(3).equalsIgnoreCase("none")) {
                        warnings.add(OvpnText.get("ov_config_12"));
                    }
                    break;
                case "http-proxy-option": {
                    String option = arg(args, 1, name).toUpperCase(Locale.US);
                    if (option.equals("VERSION")) {
                        proxyVersion = arg(args, 2, name);
                    } else if (option.equals("AGENT")) {
                        proxyAgent = joinFrom(args, 2);
                    } else if (option.equals("CUSTOM-HEADER")) {
                        String header = arg(args, 2, name);
                        String value = joinFrom(args, 3);
                        proxyHeaders.add(value.isEmpty() ? header : header + ": " + value);
                    }
                    break;
                }
                case "fragment":
                    throw new OvpnException(OvpnText.get("ov_config_13"));
                case "tls-server":
                case "server":
                case "mode":
                    if (name.equals("mode") && args.size() > 1 && args.get(1).equalsIgnoreCase("p2p")) break;
                    throw new OvpnException(OvpnText.get("ov_config_14"));
                default:
                    if (!IGNORED.contains(name)) warnings.add(OvpnText.get("ov_config_15", name));
            }
        }

        void requireInline(String name, List<String> args) throws OvpnException {
            if (args.size() > 1 && !args.get(1).equalsIgnoreCase("[inline]")) {
                throw new OvpnException(OvpnText.get("ovpn_err_external_file", name, args.get(1)));
            }
        }

        static String joinFrom(List<String> args, int index) {
            if (args.size() <= index) return "";
            return String.join(" ", args.subList(index, args.size()));
        }

        static int parseDirection(String value) throws OvpnException {
            if (value.equals("0")) return 0;
            if (value.equals("1")) return 1;
            throw new OvpnException(OvpnText.get("ov_config_16", value));
        }

        static int parseNumber(String value) throws OvpnException {
            try {
                return Math.max(0, Integer.parseInt(value));
            } catch (NumberFormatException error) {
                throw new OvpnException(OvpnText.get("ov_config_17", value));
            }
        }

        OvpnConfig build() throws OvpnException {
            for (String[] remote : pendingRemotes) {
                List<String> args = new ArrayList<>();
                Collections.addAll(args, remote);
                addRemote(args, defaultTcp, defaultPort);
            }
            if (remotes.isEmpty()) throw new OvpnException(OvpnText.get("ov_config_18"));
            if (inline.get("ca") == null && pkcs12 == null) {
                throw new OvpnException(OvpnText.get("ov_config_19"));
            }
            boolean hasCert = inline.get("cert") != null;
            boolean hasKey = inline.get("key") != null;
            if (hasCert != hasKey) throw new OvpnException(OvpnText.get("ov_config_20"));
            if (!hasCert && pkcs12 == null && !authUserPass) {
                throw new OvpnException(OvpnText.get("ov_config_21"));
            }
            if (tlsAuthReferenced && tlsAuthKey == null) throw new OvpnException(OvpnText.get("ov_config_22"));
            if (tlsCryptV2Referenced && tlsCryptV2Key == null) throw new OvpnException(OvpnText.get("ov_config_23"));
            int wrappers = (tlsAuthKey != null ? 1 : 0) + (tlsCryptKey != null ? 1 : 0) + (tlsCryptV2Key != null ? 1 : 0);
            if (wrappers > 1) throw new OvpnException(OvpnText.get("ov_config_24"));
            if (tlsCryptReferenced && tlsCryptKey == null) throw new OvpnException(OvpnText.get("ov_config_25"));
            if (tlsAuthKey != null && tlsCryptKey != null) {
                throw new OvpnException(OvpnText.get("ov_config_26"));
            }
            if (tlsAuthKey != null && OvpnControlWrapper.hmacLength(authDigest) <= 0) {
                throw new OvpnException(OvpnText.get("ov_config_27", authDigest));
            }
            return new OvpnConfig(this);
        }
    }

    static String normalizeCipher(String name) {
        String upper = name.trim().toUpperCase(Locale.US);
        if (upper.equals("CHACHA20POLY1305")) return "CHACHA20-POLY1305";
        return upper;
    }

    private static final java.util.Set<String> IGNORED = new java.util.HashSet<>(java.util.Arrays.asList(
            "client", "tls-client", "pull", "nobind", "persist-key", "persist-tun", "resolv-retry",
            "verb", "mute", "mute-replay-warnings", "sndbuf", "rcvbuf", "float", "explicit-exit-notify",
            "route", "route-ipv6", "redirect-gateway", "block-outside-dns", "dhcp-option", "script-security",
            "up", "down", "tun-mtu", "mssfix", "remote-cert-eku", "remote-cert-ku", "server-poll-timeout",
            "connect-retry", "connect-retry-max", "connect-timeout", "hand-window", "ignore-unknown-option",
            "pull-filter", "route-nopull", "auth-nocache", "allow-compression", "tun-mtu-extra", "user",
            "group", "setenv", "setenv-safe", "push-peer-info", "tls-version-min", "tls-version-max",
            "tls-cipher", "tls-ciphersuites", "tls-cert-profile", "auth-retry", "comp-noadapt", "route-delay",
            "route-method", "register-dns", "tun-ipv6", "topology", "ifconfig-nowarn", "auth-token-user",
            "remote-random-hostname", "machine-readable-output", "management", "management-query-passwords",
            "management-hold", "data-ciphers-fallback", "tls-timeout", "reneg-bytes", "reneg-pkts", "inactive",
            "replay-window", "mtu-test", "ping-timer-rem", "disable-occ", "windows-driver", "dev-node",
            "lport", "bind", "local", "fast-io", "txqueuelen", "key-method", "auth-token", "static-challenge",
            "route-metric", "ip-win32", "block-ipv6", "x509-track", "pkcs11-id", "pkcs11-providers",
            "cryptoapicert", "redirect-private", "max-routes", "ifconfig-ipv6", "tls-exit", "ping-exit",
            "socket-flags", "passtos", "show-net-up", "dns", "auth-gen-token"
    ));
}
