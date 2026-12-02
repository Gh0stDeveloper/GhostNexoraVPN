package com.ghostnexora.vpn.tunnel.openvpn;

import java.security.GeneralSecurityException;
import java.security.MessageDigest;
import java.util.Arrays;
import java.util.Locale;

import javax.crypto.Cipher;
import javax.crypto.Mac;
import javax.crypto.spec.IvParameterSpec;
import javax.crypto.spec.SecretKeySpec;

/**
 * Protection of control channel packets.
 *
 * <p>Wire layouts (op = opcode/key id byte, sid = 8-byte session id, body =
 * everything from the ack array onward):</p>
 * <ul>
 *   <li>plain: {@code op sid body}</li>
 *   <li>tls-auth: {@code op sid hmac pid time body}; the HMAC covers
 *       {@code pid time op sid body}</li>
 *   <li>tls-crypt: {@code op sid pid time tag ciphertext}; the tag is
 *       HMAC-SHA256 over {@code op sid pid time body} and the body is encrypted
 *       with AES-256-CTR using the first 16 bytes of the tag as IV</li>
 * </ul>
 */
abstract class OvpnControlWrapper {
    static final int HEADER = 9;

    abstract byte[] wrap(byte op, byte[] sessionId, byte[] body) throws GeneralSecurityException;

    /** Returns the body of a received packet, or null when it fails authentication or replay checks. */
    abstract byte[] unwrap(byte[] packet, int length);

    static OvpnControlWrapper create(OvpnConfig config) throws OvpnException {
        try {
            if (config.tlsCryptV2Key != null) return new TlsCrypt(config.tlsCryptV2Key, config.tlsCryptV2Wkc);
            if (config.tlsCryptKey != null) return new TlsCrypt(config.tlsCryptKey, null);
            if (config.tlsAuthKey != null) return new TlsAuth(config.tlsAuthKey, config.keyDirection, config.authDigest);
            return new Plain();
        } catch (GeneralSecurityException error) {
            throw new OvpnException("No se pudo preparar la protección del canal de control", error);
        }
    }

    static int hmacLength(String digest) {
        switch (digest.toUpperCase(Locale.US)) {
            case "MD5": return 16;
            case "SHA1": return 20;
            case "SHA224": return 28;
            case "SHA256": return 32;
            case "SHA384": return 48;
            case "SHA512": return 64;
            default: return -1;
        }
    }

    boolean usesTlsCryptV2() {
        return this instanceof TlsCrypt && ((TlsCrypt) this).wrappedClientKey != null;
    }

    static String macAlgorithm(String digest) {
        return "Hmac" + digest.toUpperCase(Locale.US);
    }

    static final class Plain extends OvpnControlWrapper {
        @Override
        byte[] wrap(byte op, byte[] sessionId, byte[] body) {
            byte[] out = new byte[HEADER + body.length];
            out[0] = op;
            System.arraycopy(sessionId, 0, out, 1, 8);
            System.arraycopy(body, 0, out, HEADER, body.length);
            return out;
        }

        @Override
        byte[] unwrap(byte[] packet, int length) {
            if (length < HEADER + 1) return null;
            return Arrays.copyOfRange(packet, HEADER, length);
        }
    }

    /** 32-bit packet id plus 32-bit time, with a sliding replay window. */
    static final class ReplayCounter {
        private long nextSend = 1;
        private long highest = 0;
        private long window = 0;

        synchronized long nextId() {
            return nextSend++;
        }

        synchronized boolean accept(long id) {
            if (id == 0) return false;
            if (id > highest) {
                long shift = id - highest;
                window = shift >= 64 ? 0 : window << shift;
                window |= 1;
                highest = id;
                return true;
            }
            long offset = highest - id;
            if (offset >= 64) return false;
            long bit = 1L << offset;
            if ((window & bit) != 0) return false;
            window |= bit;
            return true;
        }
    }

    static void putInt(byte[] out, int offset, long value) {
        out[offset] = (byte) (value >>> 24);
        out[offset + 1] = (byte) (value >>> 16);
        out[offset + 2] = (byte) (value >>> 8);
        out[offset + 3] = (byte) value;
    }

    static long getInt(byte[] in, int offset) {
        return ((in[offset] & 0xFFL) << 24) | ((in[offset + 1] & 0xFFL) << 16)
                | ((in[offset + 2] & 0xFFL) << 8) | (in[offset + 3] & 0xFFL);
    }

    static final class TlsAuth extends OvpnControlWrapper {
        private final String algorithm;
        private final int macLength;
        private final SecretKeySpec outKey;
        private final SecretKeySpec inKey;
        private final ReplayCounter replay = new ReplayCounter();

        TlsAuth(byte[] staticKey, int direction, String digest) throws GeneralSecurityException {
            algorithm = macAlgorithm(digest);
            macLength = hmacLength(digest);
            // Client side: key-direction 1 sends with slot 1 and receives with slot 0.
            int outSlot = direction < 0 ? 0 : direction;
            int inSlot = direction < 0 ? 0 : 1 - direction;
            outKey = new SecretKeySpec(OvpnStaticKey.hmacKey(staticKey, outSlot, macLength), algorithm);
            inKey = new SecretKeySpec(OvpnStaticKey.hmacKey(staticKey, inSlot, macLength), algorithm);
            Mac.getInstance(algorithm).init(outKey);
        }

        @Override
        byte[] wrap(byte op, byte[] sessionId, byte[] body) throws GeneralSecurityException {
            byte[] out = new byte[HEADER + macLength + 8 + body.length];
            out[0] = op;
            System.arraycopy(sessionId, 0, out, 1, 8);
            int pidOffset = HEADER + macLength;
            putInt(out, pidOffset, replay.nextId());
            putInt(out, pidOffset + 4, System.currentTimeMillis() / 1000L);
            System.arraycopy(body, 0, out, pidOffset + 8, body.length);
            byte[] mac = compute(outKey, out, out.length);
            System.arraycopy(mac, 0, out, HEADER, macLength);
            return out;
        }

        @Override
        byte[] unwrap(byte[] packet, int length) {
            int pidOffset = HEADER + macLength;
            if (length < pidOffset + 8 + 1) return null;
            try {
                byte[] expected = compute(inKey, packet, length);
                byte[] received = Arrays.copyOfRange(packet, HEADER, pidOffset);
                if (!MessageDigest.isEqual(expected, received)) return null;
            } catch (GeneralSecurityException error) {
                return null;
            }
            if (!replay.accept(getInt(packet, pidOffset))) return null;
            return Arrays.copyOfRange(packet, pidOffset + 8, length);
        }

        /** HMAC over pid, time, op, sid and body (the wire order minus the HMAC field). */
        private byte[] compute(SecretKeySpec key, byte[] packet, int length) throws GeneralSecurityException {
            int pidOffset = HEADER + macLength;
            Mac mac = Mac.getInstance(algorithm);
            mac.init(key);
            mac.update(packet, pidOffset, 8);
            mac.update(packet, 0, HEADER);
            mac.update(packet, pidOffset + 8, length - pidOffset - 8);
            return mac.doFinal();
        }
    }

    static final class TlsCrypt extends OvpnControlWrapper {
        private static final int TAG = 32;
        private static final int PREFIX = HEADER + 8;
        private final SecretKeySpec outCipher;
        private final SecretKeySpec outMac;
        private final SecretKeySpec inCipher;
        private final SecretKeySpec inMac;
        private final ReplayCounter replay = new ReplayCounter();
        private final byte[] wrappedClientKey;

        /** @param wrappedClientKey tls-crypt-v2 WKc appended to the initial reset, or null for tls-crypt. */
        TlsCrypt(byte[] staticKey, byte[] wrappedClientKey) throws GeneralSecurityException {
            this.wrappedClientKey = wrappedClientKey;
            // The client always uses the inverse key direction for tls-crypt.
            outCipher = new SecretKeySpec(OvpnStaticKey.cipherKey(staticKey, 1, 32), "AES");
            outMac = new SecretKeySpec(OvpnStaticKey.hmacKey(staticKey, 1, 32), "HmacSHA256");
            inCipher = new SecretKeySpec(OvpnStaticKey.cipherKey(staticKey, 0, 32), "AES");
            inMac = new SecretKeySpec(OvpnStaticKey.hmacKey(staticKey, 0, 32), "HmacSHA256");
            Cipher.getInstance("AES/CTR/NoPadding");
        }

        @Override
        byte[] wrap(byte op, byte[] sessionId, byte[] body) throws GeneralSecurityException {
            byte[] out = new byte[PREFIX + TAG + body.length];
            out[0] = op;
            System.arraycopy(sessionId, 0, out, 1, 8);
            putInt(out, HEADER, replay.nextId());
            putInt(out, HEADER + 4, System.currentTimeMillis() / 1000L);
            Mac mac = Mac.getInstance("HmacSHA256");
            mac.init(outMac);
            mac.update(out, 0, PREFIX);
            mac.update(body);
            byte[] tag = mac.doFinal();
            System.arraycopy(tag, 0, out, PREFIX, TAG);
            Cipher cipher = Cipher.getInstance("AES/CTR/NoPadding");
            cipher.init(Cipher.ENCRYPT_MODE, outCipher, new IvParameterSpec(Arrays.copyOf(tag, 16)));
            byte[] encrypted = cipher.doFinal(body);
            System.arraycopy(encrypted, 0, out, PREFIX + TAG, encrypted.length);
            if (wrappedClientKey != null && ((op & 0xFF) >>> 3) == OvpnSession.P_CONTROL_HARD_RESET_CLIENT_V3) {
                byte[] withKey = Arrays.copyOf(out, out.length + wrappedClientKey.length);
                System.arraycopy(wrappedClientKey, 0, withKey, out.length, wrappedClientKey.length);
                return withKey;
            }
            return out;
        }

        @Override
        byte[] unwrap(byte[] packet, int length) {
            if (length < PREFIX + TAG + 1) return null;
            try {
                byte[] tag = Arrays.copyOfRange(packet, PREFIX, PREFIX + TAG);
                Cipher cipher = Cipher.getInstance("AES/CTR/NoPadding");
                cipher.init(Cipher.DECRYPT_MODE, inCipher, new IvParameterSpec(Arrays.copyOf(tag, 16)));
                byte[] body = cipher.doFinal(packet, PREFIX + TAG, length - PREFIX - TAG);
                Mac mac = Mac.getInstance("HmacSHA256");
                mac.init(inMac);
                mac.update(packet, 0, PREFIX);
                mac.update(body);
                if (!MessageDigest.isEqual(mac.doFinal(), tag)) return null;
                if (!replay.accept(getInt(packet, HEADER))) return null;
                return body;
            } catch (GeneralSecurityException error) {
                return null;
            }
        }
    }
}
