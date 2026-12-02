package com.ghostnexora.vpn.tunnel.openvpn;

import java.util.Arrays;

/**
 * OpenVPN static key file ("OpenVPN Static key V1"): 256 bytes split in two
 * 128-byte slots, each holding a 64-byte cipher key and a 64-byte HMAC key.
 */
final class OvpnStaticKey {
    static final int LENGTH = 256;

    private OvpnStaticKey() {
    }

    static byte[] parse(String text) throws OvpnException {
        StringBuilder hex = new StringBuilder();
        boolean inside = false;
        boolean sawMarkers = text.contains("-----BEGIN");
        for (String raw : text.replace("\r", "").split("\n")) {
            String line = raw.trim();
            if (line.startsWith("-----BEGIN")) {
                inside = true;
                continue;
            }
            if (line.startsWith("-----END")) break;
            if (line.isEmpty() || line.startsWith("#")) continue;
            if (inside || !sawMarkers) hex.append(line);
        }
        if (hex.length() != LENGTH * 2) throw new OvpnException("La clave estática (tls-auth/tls-crypt) no es válida");
        byte[] key = new byte[LENGTH];
        for (int i = 0; i < LENGTH; i++) {
            int hi = Character.digit(hex.charAt(i * 2), 16);
            int lo = Character.digit(hex.charAt(i * 2 + 1), 16);
            if (hi < 0 || lo < 0) throw new OvpnException("La clave estática contiene caracteres no hexadecimales");
            key[i] = (byte) ((hi << 4) | lo);
        }
        return key;
    }

    /**
     * tls-crypt-v2 client key: base64 of Kc (256 bytes) followed by the
     * server-wrapped key WKc, which the client sends to the server verbatim.
     */
    static byte[] parseTlsCryptV2Client(String text) throws OvpnException {
        StringBuilder base64 = new StringBuilder();
        for (String raw : text.replace("\r", "").split("\n")) {
            String line = raw.trim();
            if (line.isEmpty() || line.startsWith("-----") || line.startsWith("#")) continue;
            base64.append(line);
        }
        byte[] decoded;
        try {
            decoded = java.util.Base64.getDecoder().decode(base64.toString());
        } catch (IllegalArgumentException error) {
            throw new OvpnException("La clave tls-crypt-v2 no es base64 válida");
        }
        if (decoded.length <= LENGTH + 2) throw new OvpnException("La clave tls-crypt-v2 del cliente no es válida");
        return decoded;
    }

    static byte[] cipherKey(byte[] key, int slot, int length) {
        int offset = slot * 128;
        return Arrays.copyOfRange(key, offset, offset + length);
    }

    static byte[] hmacKey(byte[] key, int slot, int length) {
        int offset = slot * 128 + 64;
        return Arrays.copyOfRange(key, offset, offset + length);
    }
}
