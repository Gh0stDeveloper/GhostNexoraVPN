package com.ghostnexora.vpn.tunnel.openvpn;

import java.io.ByteArrayOutputStream;
import java.nio.charset.StandardCharsets;
import java.security.GeneralSecurityException;
import java.security.SecureRandom;
import java.util.Arrays;

import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;

/**
 * Key method 2: the key material exchange sent inside the TLS channel after
 * the handshake, and the derivation of the 256-byte data channel key block.
 *
 * <p>Client message: {@code u32 0, u8 2, pre_master[48], random1[32],
 * random2[32], options, username, password, peer_info}; strings are a
 * big-endian u16 length (including the trailing NUL) followed by the bytes.
 * The server message carries random1 and random2 only.</p>
 */
final class OvpnKeyMethod {
    static final int PRE_MASTER = 48;
    static final int RANDOM = 32;
    static final int KEY_BLOCK = 256;

    final byte[] preMaster = new byte[PRE_MASTER];
    final byte[] clientRandom1 = new byte[RANDOM];
    final byte[] clientRandom2 = new byte[RANDOM];

    OvpnKeyMethod(SecureRandom random) {
        random.nextBytes(preMaster);
        random.nextBytes(clientRandom1);
        random.nextBytes(clientRandom2);
    }

    byte[] clientMessage(String options, String username, String password, String peerInfo) {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        out.write(0);
        out.write(0);
        out.write(0);
        out.write(0);
        out.write(2);
        out.write(preMaster, 0, PRE_MASTER);
        out.write(clientRandom1, 0, RANDOM);
        out.write(clientRandom2, 0, RANDOM);
        writeString(out, options);
        if (username != null) {
            writeString(out, username);
            writeString(out, password != null ? password : "");
        } else {
            writeEmpty(out);
            writeEmpty(out);
        }
        writeString(out, peerInfo);
        return out.toByteArray();
    }

    /** Server random values parsed from the server key method 2 message. */
    static final class ServerKeys {
        final byte[] random1;
        final byte[] random2;
        final String options;

        ServerKeys(byte[] random1, byte[] random2, String options) {
            this.random1 = random1;
            this.random2 = random2;
            this.options = options;
        }
    }

    /**
     * Parses the server message from the start of {@code data}. Returns null
     * when more bytes are needed; otherwise the number of consumed bytes is
     * stored in {@code consumed[0]}.
     */
    static ServerKeys parseServer(byte[] data, int length, int[] consumed) throws OvpnException {
        int minimum = 4 + 1 + RANDOM * 2 + 2;
        if (length < minimum) return null;
        if (data[0] != 0 || data[1] != 0 || data[2] != 0 || data[3] != 0) {
            throw new OvpnException("Respuesta de intercambio de claves inesperada");
        }
        if ((data[4] & 0x0F) != 2) throw new OvpnException("El servidor usa un método de claves no compatible");
        byte[] random1 = Arrays.copyOfRange(data, 5, 5 + RANDOM);
        byte[] random2 = Arrays.copyOfRange(data, 5 + RANDOM, 5 + 2 * RANDOM);
        int offset = 5 + 2 * RANDOM;
        int optionsLength = ((data[offset] & 0xFF) << 8) | (data[offset + 1] & 0xFF);
        if (length < offset + 2 + optionsLength) return null;
        String options = optionsLength == 0 ? ""
                : new String(data, offset + 2, Math.max(0, optionsLength - 1), StandardCharsets.UTF_8);
        consumed[0] = offset + 2 + optionsLength;
        return new ServerKeys(random1, random2, options);
    }

    /** Derives the 256-byte key block with the OpenVPN TLS 1.0 style PRF. */
    byte[] deriveKeyBlock(ServerKeys server, byte[] clientSessionId, byte[] serverSessionId)
            throws GeneralSecurityException {
        byte[] master = prf(preMaster, "OpenVPN master secret",
                concat(clientRandom1, server.random1), PRE_MASTER);
        byte[] block = prf(master, "OpenVPN key expansion",
                concat(clientRandom2, server.random2, clientSessionId, serverSessionId), KEY_BLOCK);
        Arrays.fill(master, (byte) 0);
        return block;
    }

    void wipe() {
        Arrays.fill(preMaster, (byte) 0);
        Arrays.fill(clientRandom1, (byte) 0);
        Arrays.fill(clientRandom2, (byte) 0);
    }

    /** TLS 1.0 PRF: P_MD5(S1, label+seed) XOR P_SHA1(S2, label+seed). */
    static byte[] prf(byte[] secret, String label, byte[] seed, int length) throws GeneralSecurityException {
        byte[] labelSeed = concat(label.getBytes(StandardCharsets.US_ASCII), seed);
        int half = (secret.length + 1) / 2;
        byte[] s1 = Arrays.copyOfRange(secret, 0, half);
        byte[] s2 = Arrays.copyOfRange(secret, secret.length - half, secret.length);
        byte[] md5 = pHash("HmacMD5", s1, labelSeed, length);
        byte[] sha1 = pHash("HmacSHA1", s2, labelSeed, length);
        byte[] out = new byte[length];
        for (int i = 0; i < length; i++) out[i] = (byte) (md5[i] ^ sha1[i]);
        return out;
    }

    private static byte[] pHash(String algorithm, byte[] secret, byte[] seed, int length)
            throws GeneralSecurityException {
        Mac mac = Mac.getInstance(algorithm);
        mac.init(new SecretKeySpec(secret, algorithm));
        byte[] out = new byte[length];
        byte[] a = seed;
        int offset = 0;
        while (offset < length) {
            a = mac.doFinal(a);
            mac.update(a);
            byte[] chunk = mac.doFinal(seed);
            int count = Math.min(chunk.length, length - offset);
            System.arraycopy(chunk, 0, out, offset, count);
            offset += count;
        }
        return out;
    }

    static byte[] concat(byte[]... parts) {
        int length = 0;
        for (byte[] part : parts) length += part.length;
        byte[] out = new byte[length];
        int offset = 0;
        for (byte[] part : parts) {
            System.arraycopy(part, 0, out, offset, part.length);
            offset += part.length;
        }
        return out;
    }

    private static void writeString(ByteArrayOutputStream out, String value) {
        byte[] bytes = value.getBytes(StandardCharsets.UTF_8);
        int length = bytes.length + 1;
        out.write((length >> 8) & 0xFF);
        out.write(length & 0xFF);
        out.write(bytes, 0, bytes.length);
        out.write(0);
    }

    private static void writeEmpty(ByteArrayOutputStream out) {
        out.write(0);
        out.write(0);
    }
}
