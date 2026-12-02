package com.ghostnexora.vpn.tunnel.openvpn;

import java.security.GeneralSecurityException;
import java.security.spec.AlgorithmParameterSpec;
import java.util.Arrays;
import java.util.Locale;

import javax.crypto.Cipher;
import javax.crypto.spec.GCMParameterSpec;
import javax.crypto.spec.IvParameterSpec;
import javax.crypto.spec.SecretKeySpec;

/**
 * AEAD data channel for one key id.
 *
 * <p>Packet layout: {@code head packet_id(4) tag(16) ciphertext}, where head is
 * the opcode byte (P_DATA_V1) or the opcode plus 3-byte peer id (P_DATA_V2).
 * The nonce is {@code packet_id || implicit IV(8)}; the implicit IV comes from
 * the HMAC part of the key slot. The additional data is the packet id for
 * P_DATA_V1, and head + packet id for P_DATA_V2.</p>
 */
final class OvpnDataCipher {
    static final int TAG = 16;

    private final String name;
    private final boolean chacha;
    private final SecretKeySpec encryptKey;
    private final SecretKeySpec decryptKey;
    private final byte[] encryptIv;
    private final byte[] decryptIv;
    private final String transformation;
    private long sendPacketId = 1;
    private final OvpnControlWrapper.ReplayCounter replay = new OvpnControlWrapper.ReplayCounter();

    /**
     * @param keyBlock 256 bytes of key material; the client encrypts with slot 0
     *                 and decrypts with slot 1 (the server uses the inverse).
     */
    OvpnDataCipher(String cipherName, byte[] keyBlock) throws OvpnException {
        name = OvpnConfig.normalizeCipher(cipherName);
        int keyLength = keyLength(name);
        if (keyLength <= 0) throw new OvpnException("Cifrado de datos no compatible todavía: " + cipherName);
        chacha = name.equals("CHACHA20-POLY1305");
        String algorithm = chacha ? "ChaCha20" : "AES";
        encryptKey = new SecretKeySpec(OvpnStaticKey.cipherKey(keyBlock, 0, keyLength), algorithm);
        decryptKey = new SecretKeySpec(OvpnStaticKey.cipherKey(keyBlock, 1, keyLength), algorithm);
        encryptIv = OvpnStaticKey.hmacKey(keyBlock, 0, 8);
        decryptIv = OvpnStaticKey.hmacKey(keyBlock, 1, 8);
        String found = chacha ? chachaTransformation() : "AES/GCM/NoPadding";
        if (found == null) throw new OvpnException("Este dispositivo no admite " + name);
        transformation = found;
    }

    String name() { return name; }

    static boolean isSupported(String cipherName) {
        String normalized = OvpnConfig.normalizeCipher(cipherName);
        if (keyLength(normalized) <= 0) return false;
        return !normalized.equals("CHACHA20-POLY1305") || chachaTransformation() != null;
    }

    private static int keyLength(String name) {
        switch (name.toUpperCase(Locale.US)) {
            case "AES-128-GCM": return 16;
            case "AES-192-GCM": return 24;
            case "AES-256-GCM": return 32;
            case "CHACHA20-POLY1305": return 32;
            default: return -1;
        }
    }

    private static volatile String chachaName;
    private static volatile boolean chachaProbed;

    private static String chachaTransformation() {
        if (chachaProbed) return chachaName;
        for (String candidate : new String[]{"ChaCha20/Poly1305/NoPadding", "ChaCha20-Poly1305"}) {
            try {
                Cipher.getInstance(candidate);
                chachaName = candidate;
                break;
            } catch (GeneralSecurityException ignored) {
                // try the next name
            }
        }
        chachaProbed = true;
        return chachaName;
    }

    /** Encrypts {@code plaintext}; {@code head} is the 1- or 4-byte opcode prefix. */
    synchronized byte[] encrypt(byte[] head, byte[] plaintext, int offset, int length) throws GeneralSecurityException {
        long packetId = sendPacketId++;
        byte[] out = new byte[head.length + 4 + TAG + length];
        System.arraycopy(head, 0, out, 0, head.length);
        OvpnControlWrapper.putInt(out, head.length, packetId);
        Cipher cipher = Cipher.getInstance(transformation);
        cipher.init(Cipher.ENCRYPT_MODE, encryptKey, spec(nonce(packetId, encryptIv)));
        if (head.length == 4) {
            cipher.updateAAD(out, 0, 8);
        } else {
            cipher.updateAAD(out, head.length, 4);
        }
        byte[] sealed = cipher.doFinal(plaintext, offset, length);
        // JCE appends the tag; OpenVPN places it before the ciphertext.
        int ctLength = sealed.length - TAG;
        System.arraycopy(sealed, ctLength, out, head.length + 4, TAG);
        System.arraycopy(sealed, 0, out, head.length + 4 + TAG, ctLength);
        return out;
    }

    /** Decrypts a data packet whose head is {@code headLength} bytes; returns null when it is invalid or replayed. */
    byte[] decrypt(byte[] packet, int length, int headLength) {
        if (length < headLength + 4 + TAG) return null;
        long packetId = OvpnControlWrapper.getInt(packet, headLength);
        try {
            Cipher cipher = Cipher.getInstance(transformation);
            cipher.init(Cipher.DECRYPT_MODE, decryptKey, spec(nonce(packetId, decryptIv)));
            if (headLength == 4) {
                cipher.updateAAD(packet, 0, 8);
            } else {
                cipher.updateAAD(packet, headLength, 4);
            }
            int ctOffset = headLength + 4 + TAG;
            int ctLength = length - ctOffset;
            byte[] joined = new byte[ctLength + TAG];
            System.arraycopy(packet, ctOffset, joined, 0, ctLength);
            System.arraycopy(packet, headLength + 4, joined, ctLength, TAG);
            byte[] plaintext = cipher.doFinal(joined);
            synchronized (replay) {
                if (!replay.accept(packetId)) return null;
            }
            return plaintext;
        } catch (GeneralSecurityException error) {
            return null;
        }
    }

    private AlgorithmParameterSpec spec(byte[] nonce) {
        return chacha ? new IvParameterSpec(nonce) : new GCMParameterSpec(TAG * 8, nonce);
    }

    private static byte[] nonce(long packetId, byte[] implicitIv) {
        byte[] nonce = new byte[12];
        OvpnControlWrapper.putInt(nonce, 0, packetId);
        System.arraycopy(implicitIv, 0, nonce, 4, 8);
        return nonce;
    }

    /** Wipes key references that are no longer needed (best effort). */
    void destroy() {
        Arrays.fill(encryptIv, (byte) 0);
        Arrays.fill(decryptIv, (byte) 0);
    }
}
