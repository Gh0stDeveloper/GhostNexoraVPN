package com.ghostnexora.vpn.ui.screens.profiles;

import java.util.ArrayList;
import java.util.List;

/**
 * Rewrites the proxy-authentication directives of an .ovpn text.
 *
 * <p>The app proxy (host/port/type) lives in the profile columns; its
 * credentials and custom headers live in the .ovpn text itself, using the
 * directives the OpenVPN parser already understands:
 * {@code http-proxy-user-pass [inline]} with its inline block, and
 * {@code http-proxy-option CUSTOM-HEADER}. This helper removes any previous
 * occurrence of those directives and appends the current values, so the
 * editor can round-trip them without touching the engine.</p>
 */
public final class OvpnProxyAuth {
    private OvpnProxyAuth() {
    }

    /**
     * @param payload  .ovpn text, may be blank
     * @param username proxy user name; blank removes the auth block
     * @param password proxy password; only used with a user name
     * @param headers  custom headers, one {@code Name: value} line each
     */
    public static String apply(String payload, String username, String password, List<String> headers) {
        List<String> kept = new ArrayList<>();
        String source = payload == null ? "" : payload;
        boolean inAuthBlock = false;
        for (String raw : source.split("\n", -1)) {
            String line = raw.endsWith("\r") ? raw.substring(0, raw.length() - 1) : raw;
            String trimmed = line.trim();
            if (inAuthBlock) {
                if (trimmed.equalsIgnoreCase("</http-proxy-user-pass>")) inAuthBlock = false;
                continue;
            }
            if (trimmed.equalsIgnoreCase("<http-proxy-user-pass>")) {
                inAuthBlock = true;
                continue;
            }
            if (isDirective(trimmed, "http-proxy-user-pass")) continue;
            if (isCustomHeader(trimmed)) continue;
            kept.add(line);
        }
        while (!kept.isEmpty() && kept.get(kept.size() - 1).trim().isEmpty()) kept.remove(kept.size() - 1);
        String user = username == null ? "" : username.trim();
        List<String> cleanHeaders = new ArrayList<>();
        if (headers != null) {
            for (String header : headers) {
                String value = header == null ? "" : header.trim();
                if (!value.isEmpty()) cleanHeaders.add(value);
            }
        }
        if (user.isEmpty() && cleanHeaders.isEmpty()) {
            return kept.isEmpty() ? "" : String.join("\n", kept) + "\n";
        }
        StringBuilder out = new StringBuilder();
        for (String line : kept) out.append(line).append('\n');
        if (!user.isEmpty()) {
            out.append("http-proxy-user-pass [inline]\n");
            out.append("<http-proxy-user-pass>\n");
            out.append(user).append('\n');
            out.append(password == null ? "" : password).append('\n');
            out.append("</http-proxy-user-pass>\n");
        }
        for (String header : cleanHeaders) {
            out.append("http-proxy-option CUSTOM-HEADER ").append(header).append('\n');
        }
        return out.toString();
    }

    /** True when the line is a directive with the given name (leading dashes allowed). */
    static boolean isDirective(String trimmed, String name) {
        String lower = trimmed.toLowerCase(java.util.Locale.US);
        if (lower.startsWith("--")) lower = lower.substring(2);
        return lower.equals(name) || lower.startsWith(name + " ") || lower.startsWith(name + "\t");
    }

    /** True for an http-proxy-option CUSTOM-HEADER line (other options are kept). */
    static boolean isCustomHeader(String trimmed) {
        String lower = trimmed.toLowerCase(java.util.Locale.US);
        if (lower.startsWith("--")) lower = lower.substring(2);
        if (!lower.startsWith("http-proxy-option")) return false;
        String rest = lower.substring("http-proxy-option".length()).trim();
        return rest.startsWith("custom-header");
    }
}
