package com.ghostnexora.vpn.tunnel.openvpn;

import java.security.GeneralSecurityException;
import java.security.MessageDigest;
import java.security.SecureRandom;
import java.security.spec.AlgorithmParameterSpec;
import java.util.Arrays;
import java.util.Locale;

import javax.crypto.Cipher;
import javax.crypto.Mac;
import javax.crypto.spec.GCMParameterSpec;
import javax.crypto.spec.IvParameterSpec;
import javax.crypto.spec.SecretKeySpec;

/**
 * Data channel protection for one key id. The client encrypts with slot 0 of
 * the key block and decrypts with slot 1 (the server uses the inverse).
 *
 * <p>AEAD (AES-GCM, ChaCha20-Poly1305): {@code head packet_id(4) tag(16)
 * ciphertext}; nonce = {@code packet_id || implicit IV(8)} taken from the HMAC
 * part of the slot; additional data = packet id (P_DATA_V1) or head + packet id
 * (P_DATA_V2).</p>
 *
 * <p>CBC (legacy): {@code head hmac IV ciphertext}; the plaintext is
 * {@code packet_id(4) || payload} padded with PKCS#7, and the HMAC (the
 * {@code auth} digest) covers IV and ciphertext.</p>
 */
final class OvpnDataCipher {
    static final int TAG = 16;

    private final String name;
    private final boolean aead;
    private final boolean chacha;
    private final SecretKeySpec encryptKey;
    private final SecretKeySpec decryptKey;
    private final byte[] encryptIv;
    private final byte[] decryptIv;
    private final String transformation;
    private final int blockSize;
    private final String macAlgorithm;
    private final SecretKeySpec encryptMac;
    private final SecretKeySpec decryptMac;
    private final int macLength;
    private final SecureRandom random = new SecureRandom();
    private long sendPacketId = 1;
    private final OvpnControlWrapper.ReplayCounter replay = new OvpnControlWrapper.ReplayCounter();

    OvpnDataCipher(String cipherName, byte[] keyBlock, String authDigest) throws OvpnException {
        name = OvpnConfig.normalizeCipher(cipherName);
        Spec spec = spec(name);
        if (spec == null) throw new OvpnException("Cifrado de datos no compatible: " + cipherName);
        aead = spec.aead;
        chacha = name.equals("CHACHA20-POLY1305");
        blockSize = spec.blockSize;
        transformation = spec.transformation();
        if (transformation == null) throw new OvpnException("Este dispositivo no admite " + name);
        encryptKey = new SecretKeySpec(OvpnStaticKey.cipherKey(keyBlock, 0, spec.keyLength), spec.keyAlgorithm);
        decryptKey = new SecretKeySpec(OvpnStaticKey.cipherKey(keyBlock, 1, spec.keyLength), spec.keyAlgorithm);
        if (aead) {
            encryptIv = OvpnStaticKey.hmacKey(keyBlock, 0, 8);
            decryptIv = OvpnStaticKey.hmacKey(keyBlock, 1, 8);
            macAlgorithm = null;
            encryptMac = null;
            decryptMac = null;
            macLength = 0;
        } else {
            encryptIv = null;
            decryptIv = null;
            macLength = OvpnControlWrapper.hmacLength(authDigest);
            if (macLength <= 0) throw new OvpnException("Algoritmo auth no compatible: " + authDigest);
            macAlgorithm = OvpnControlWrapper.macAlgorithm(authDigest);
            encryptMac = new SecretKeySpec(OvpnStaticKey.hmacKey(keyBlock, 0, macLength), macAlgorithm);
            decryptMac = new SecretKeySpec(OvpnStaticKey.hmacKey(keyBlock, 1, macLength), macAlgorithm);
        }
    }

    String name() { return name; }

    boolean isAead() { return aead; }

    private static final class Spec {
        final boolean aead;
        final int keyLength;
        final int blockSize;
        final String keyAlgorithm;
        final String[] transformations;

        Spec(boolean aead, int keyLength, int blockSize, String keyAlgorithm, String... transformations) {
            this.aead = aead;
            this.keyLength = keyLength;
            this.blockSize = blockSize;
            this.keyAlgorithm = keyAlgorithm;
            this.transformations = transformations;
        }

        String transformation() {
            for (String candidate : transformations) {
                if (available(candidate)) return candidate;
            }
            return null;
        }
    }

    private static Spec spec(String name) {
        switch (name.toUpperCase(Locale.US)) {
            case "AES-128-GCM": return new Spec(true, 16, 16, "AES", "AES/GCM/NoPadding");
            case "AES-192-GCM": return new Spec(true, 24, 16, "AES", "AES/GCM/NoPadding");
            case "AES-256-GCM": return new Spec(true, 32, 16, "AES", "AES/GCM/NoPadding");
            case "CHACHA20-POLY1305":
                return new Spec(true, 32, 1, "ChaCha20", "ChaCha20/Poly1305/NoPadding", "ChaCha20-Poly1305");
            case "AES-128-CBC": return new Spec(false, 16, 16, "AES", "AES/CBC/PKCS5Padding");
            case "AES-192-CBC": return new Spec(false, 24, 16, "AES", "AES/CBC/PKCS5Padding");
            case "AES-256-CBC": return new Spec(false, 32, 16, "AES", "AES/CBC/PKCS5Padding");
            case "BF-CBC": return new Spec(false, 16, 8, "Blowfish", "Blowfish/CBC/PKCS5Padding");
            default: return null;
        }
    }

    private static final java.util.Map<String, Boolean> AVAILABLE = new java.util.concurrent.ConcurrentHashMap<>();

    private static boolean available(String transformation) {
        Boolean known = AVAILABLE.get(transformation);
        if (known != null) return known;
        boolean found;
        try {
            Cipher.getInstance(transformation);
            found = true;
        } catch (GeneralSecurityException error) {
            found = false;
        }
        AVAILABLE.put(transformation, found);
        return found;
    }

    static boolean isSupported(String cipherName) {
        Spec spec = spec(OvpnConfig.normalizeCipher(cipherName));
        return spec != null && spec.transformation() != null;
    }

    static boolean isAead(String cipherName) {
        Spec spec = spec(OvpnConfig.normalizeCipher(cipherName));
        return spec != null && spec.aead;
    }

    /** Encrypts {@code plaintext}; {@code head} is the 1- or 4-byte opcode prefix. */
    synchronized byte[] encrypt(byte[] head, byte[] plaintext, int offset, int length) throws GeneralSecurityException {
        long packetId = sendPacketId++;
        return aead ? encryptAead(head, packetId, plaintext, offset, length)
                : encryptCbc(head, packetId, plaintext, offset, length);
    }

    private byte[] encryptAead(byte[] head, long packetId, byte[] plaintext, int offset, int length)
            throws GeneralSecurityException {
        byte[] out = new byte[head.length + 4 + TAG + length];
        System.arraycopy(head, 0, out, 0, head.length);
        OvpnControlWrapper.putInt(out, head.length, packetId);
        Cipher cipher = Cipher.getInstance(transformation);
        cipher.init(Cipher.ENCRYPT_MODE, encryptKey, aeadSpec(nonce(packetId, encryptIv)));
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

    private byte[] encryptCbc(byte[] head, long packetId, byte[] plaintext, int offset, int length)
            throws GeneralSecurityException {
        byte[] iv = new byte[blockSize];
        random.nextBytes(iv);
        byte[] inner = new byte[4 + length];
        OvpnControlWrapper.putInt(inner, 0, packetId);
        System.arraycopy(plaintext, offset, inner, 4, length);
        Cipher cipher = Cipher.getInstance(transformation);
        cipher.init(Cipher.ENCRYPT_MODE, encryptKey, new IvParameterSpec(iv));
        byte[] ciphertext = cipher.doFinal(inner);
        Mac mac = Mac.getInstance(macAlgorithm);
        mac.init(encryptMac);
        mac.update(iv);
        mac.update(ciphertext);
        byte[] tag = mac.doFinal();
        byte[] out = new byte[head.length + macLength + iv.length + ciphertext.length];
        System.arraycopy(head, 0, out, 0, head.length);
        System.arraycopy(tag, 0, out, head.length, macLength);
        System.arraycopy(iv, 0, out, head.length + macLength, iv.length);
        System.arraycopy(ciphertext, 0, out, head.length + macLength + iv.length, ciphertext.length);
        return out;
    }

    /** Decrypts a data packet whose head is {@code headLength} bytes; returns null when it is invalid or replayed. */
    byte[] decrypt(byte[] packet, int length, int headLength) {
        try {
            return aead ? decryptAead(packet, length, headLength) : decryptCbc(packet, length, headLength);
        } catch (GeneralSecurityException error) {
            return null;
        }
    }

    private byte[] decryptAead(byte[] packet, int length, int headLength) throws GeneralSecurityException {
        if (length < headLength + 4 + TAG) return null;
        long packetId = OvpnControlWrapper.getInt(packet, headLength);
        Cipher cipher = Cipher.getInstance(transformation);
        cipher.init(Cipher.DECRYPT_MODE, decryptKey, aeadSpec(nonce(packetId, decryptIv)));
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
    }

    private byte[] decryptCbc(byte[] packet, int length, int headLength) throws GeneralSecurityException {
        int ivOffset = headLength + macLength;
        int ctOffset = ivOffset + blockSize;
        if (length < ctOffset + blockSize) return null;
        Mac mac = Mac.getInstance(macAlgorithm);
        mac.init(decryptMac);
        mac.update(packet, ivOffset, length - ivOffset);
        byte[] expected = mac.doFinal();
        if (!MessageDigest.isEqual(expected, Arrays.copyOfRange(packet, headLength, ivOffset))) return null;
        Cipher cipher = Cipher.getInstance(transformation);
        cipher.init(Cipher.DECRYPT_MODE, decryptKey,
                new IvParameterSpec(Arrays.copyOfRange(packet, ivOffset, ctOffset)));
        byte[] inner = cipher.doFinal(packet, ctOffset, length - ctOffset);
        if (inner.length < 4) return null;
        long packetId = OvpnControlWrapper.getInt(inner, 0);
        synchronized (replay) {
            if (!replay.accept(packetId)) return null;
        }
        return Arrays.copyOfRange(inner, 4, inner.length);
    }

    private AlgorithmParameterSpec aeadSpec(byte[] nonce) {
        return chacha ? new IvParameterSpec(nonce) : new GCMParameterSpec(TAG * 8, nonce);
    }

    private static byte[] nonce(long packetId, byte[] implicitIv) {
        byte[] nonce = new byte[12];
        OvpnControlWrapper.putInt(nonce, 0, packetId);
        System.arraycopy(implicitIv, 0, nonce, 4, 8);
        return nonce;
    }

    /** Wipes key material that is no longer needed (best effort). */
    void destroy() {
        if (encryptIv != null) Arrays.fill(encryptIv, (byte) 0);
        if (decryptIv != null) Arrays.fill(decryptIv, (byte) 0);
    }
}
