package com.ghostnexora.vpn.tunnel;

import java.io.EOFException;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.security.SecureRandom;

/**
 * HCR (HTTP/Custom Relay) wire framing.
 *
 * <p>Verified against the open DragonCore panel code:
 * {@code DragonCoreNEWCLI internal/hcr/server.go} (engine, version "0.0.3 - Patch 1")
 * and {@code DragonCoreSSH-NewWEB internal/hcr/sniff.go} (shared-port classifier).
 *
 * <p>Request header, 62 bytes fixed:
 * <pre>
 * [0]    Code (uint8): 1=Connect, 2=Data, 3=Poll, 4=Ack, 5=Close, 6=Ping
 * [1]    Version (uint8): always 0x01
 * [2:18] SessionID (16 bytes, client-chosen UUID)
 * [18:50] AuthKey (32 bytes; the reference server build reads it but never
 *        validates it — see server.go dispatchRequest — so clients send 32
 *        random bytes)
 * [50:58] Sequence (uint64 big-endian)
 * [58:62] PayloadLen (uint32 big-endian, max 262144)
 * [62:]   Payload
 * </pre>
 *
 * <p>Response header, 14 bytes fixed:
 * <pre>
 * [0]    Status (uint8): 0=Ok, 1=PollData, 2=PollTimeout, 3=Closed, 4=Error
 * [1]    Version (uint8): 0x01
 * [2:10] Sequence (uint64 big-endian)
 * [10:14] PayloadLen (uint32 big-endian)
 * [14:]   Payload
 * </pre>
 *
 * <p>Payload masking is a symmetric SHA-256 CTR-style stream cipher (from
 * {@code maskPayload} in server.go). Seed, 30 bytes: SessionID [0:16], Code
 * [16], Sequence big-endian [17:25], Direction [25] (0 = request, 1 =
 * response), BlockIndex big-endian uint32 [26:30]. Each 32-byte block of the
 * payload is XORed with SHA-256(seed). Masking twice restores the plaintext.
 *
 * <p>Server semantics the client relies on (server.go):
 * <ul>
 *   <li>Connect requires Sequence 0, empty payload and a non-zero SessionID.
 *       The Ok response carries a 32-byte token (SessionID + 16 zero bytes),
 *       masked as a response.</li>
 *   <li>Data Sequence is the ordinal packet index (0, 1, 2, ...). The Ok
 *       response carries the server's next expected index; duplicates are
 *       answered Ok idempotently, frames up to 255 ahead are buffered.</li>
 *   <li>Poll takes an optional 2-byte big-endian maxChunks payload (1..32,
 *       default 1). A PollData response carries each download frame prefixed
 *       by its uint32 big-endian length. Download frames are indexed by
 *       ordinal (one per target read, at most 16384 bytes each); the poll
 *       Sequence is the next frame index the client wants.</li>
 *   <li>Ack frees every download frame with Seq &lt;= the acked Sequence.</li>
 *   <li>Close ends the session and the server closes the connection.</li>
 * </ul>
 *
 * <p>This class is pure Java with no Android dependency so the framing can be
 * unit-tested on the JVM.
 */
public final class HcrFraming {
    public static final int REQUEST_HEADER_SIZE = 62;
    public static final int RESPONSE_HEADER_SIZE = 14;
    public static final int PROTO_VERSION = 1;
    public static final int SESSION_ID_SIZE = 16;
    public static final int AUTH_KEY_SIZE = 32;
    /** Largest payload the reference server accepts in one frame. */
    public static final int MAX_PAYLOAD = 262144;
    /** Largest single download frame the server reads from the target. */
    public static final int MAX_DOWNLOAD_FRAME = 16384;
    /** Largest gap (in frames) the server buffers for out-of-order uploads. */
    public static final int MAX_UPLOAD_REORDER = 255;

    public static final int REQ_CONNECT = 1;
    public static final int REQ_DATA = 2;
    public static final int REQ_POLL = 3;
    public static final int REQ_ACK = 4;
    public static final int REQ_CLOSE = 5;
    public static final int REQ_PING = 6;

    public static final int STATUS_OK = 0;
    public static final int STATUS_POLL_DATA = 1;
    public static final int STATUS_POLL_TIMEOUT = 2;
    public static final int STATUS_CLOSED = 3;
    public static final int STATUS_ERROR = 4;

    public static final int DIR_REQUEST = 0;
    public static final int DIR_RESPONSE = 1;

    private HcrFraming() {
    }

    /** Decoded 62-byte HCR request header. */
    public static final class RequestHeader {
        public final int code;
        public final int version;
        public final byte[] sessionId;
        public final byte[] authKey;
        public final long sequence;
        public final int payloadLen;

        RequestHeader(int code, int version, byte[] sessionId, byte[] authKey,
                      long sequence, int payloadLen) {
            this.code = code;
            this.version = version;
            this.sessionId = sessionId;
            this.authKey = authKey;
            this.sequence = sequence;
            this.payloadLen = payloadLen;
        }
    }

    /** Decoded 14-byte HCR response header. */
    public static final class ResponseHeader {
        public final int status;
        public final int version;
        public final long sequence;
        public final int payloadLen;

        ResponseHeader(int status, int version, long sequence, int payloadLen) {
            this.status = status;
            this.version = version;
            this.sequence = sequence;
            this.payloadLen = payloadLen;
        }
    }

    public static byte[] newSessionId() {
        return randomBytes(SESSION_ID_SIZE);
    }

    public static byte[] newAuthKey() {
        return randomBytes(AUTH_KEY_SIZE);
    }

    private static byte[] randomBytes(int length) {
        byte[] bytes = new byte[length];
        new SecureRandom().nextBytes(bytes);
        return bytes;
    }

    /** Serializes a 62-byte request header. No payload is included. */
    public static byte[] encodeRequestHeader(int code, byte[] sessionId, byte[] authKey,
                                             long sequence, int payloadLen) {
        if (code < REQ_CONNECT || code > REQ_PING) {
            throw new IllegalArgumentException("code out of range: " + code);
        }
        if (sessionId == null || sessionId.length != SESSION_ID_SIZE) {
            throw new IllegalArgumentException("sessionId must be 16 bytes");
        }
        if (authKey == null || authKey.length != AUTH_KEY_SIZE) {
            throw new IllegalArgumentException("authKey must be 32 bytes");
        }
        if (payloadLen < 0 || payloadLen > MAX_PAYLOAD) {
            throw new IllegalArgumentException("payloadLen out of range: " + payloadLen);
        }
        byte[] header = new byte[REQUEST_HEADER_SIZE];
        header[0] = (byte) code;
        header[1] = (byte) PROTO_VERSION;
        System.arraycopy(sessionId, 0, header, 2, SESSION_ID_SIZE);
        System.arraycopy(authKey, 0, header, 18, AUTH_KEY_SIZE);
        putLongBe(header, 50, sequence);
        putIntBe(header, 58, payloadLen);
        return header;
    }

    /** Parses and validates a 62-byte request header (same checks as the server). */
    public static RequestHeader decodeRequestHeader(byte[] buf) throws IOException {
        if (buf == null || buf.length < REQUEST_HEADER_SIZE) {
            throw new EOFException("short HCR request header");
        }
        int code = buf[0] & 0xFF;
        if (code < REQ_CONNECT || code > REQ_PING) {
            throw new IOException("invalid HCR request code: " + code);
        }
        int version = buf[1] & 0xFF;
        if (version != PROTO_VERSION) {
            throw new IOException("invalid HCR version: " + version);
        }
        int payloadLen = getIntBe(buf, 58);
        if (payloadLen < 0 || payloadLen > MAX_PAYLOAD) {
            throw new IOException("invalid HCR payload length: " + payloadLen);
        }
        byte[] sessionId = new byte[SESSION_ID_SIZE];
        byte[] authKey = new byte[AUTH_KEY_SIZE];
        System.arraycopy(buf, 2, sessionId, 0, SESSION_ID_SIZE);
        System.arraycopy(buf, 18, authKey, 0, AUTH_KEY_SIZE);
        return new RequestHeader(code, version, sessionId, authKey, getLongBe(buf, 50), payloadLen);
    }

    /** Serializes a 14-byte response header. No payload is included. */
    public static byte[] encodeResponseHeader(int status, long sequence, int payloadLen) {
        if (payloadLen < 0 || payloadLen > MAX_PAYLOAD) {
            throw new IllegalArgumentException("payloadLen out of range: " + payloadLen);
        }
        byte[] header = new byte[RESPONSE_HEADER_SIZE];
        header[0] = (byte) status;
        header[1] = (byte) PROTO_VERSION;
        putLongBe(header, 2, sequence);
        putIntBe(header, 10, payloadLen);
        return header;
    }

    /** Parses and validates a 14-byte response header. */
    public static ResponseHeader decodeResponseHeader(byte[] buf) throws IOException {
        if (buf == null || buf.length < RESPONSE_HEADER_SIZE) {
            throw new EOFException("short HCR response header");
        }
        int status = buf[0] & 0xFF;
        if (status < STATUS_OK || status > STATUS_ERROR) {
            throw new IOException("invalid HCR status: " + status);
        }
        int version = buf[1] & 0xFF;
        if (version != PROTO_VERSION) {
            throw new IOException("invalid HCR version: " + version);
        }
        int payloadLen = getIntBe(buf, 10);
        if (payloadLen < 0 || payloadLen > MAX_PAYLOAD) {
            throw new IOException("invalid HCR payload length: " + payloadLen);
        }
        return new ResponseHeader(status, version, getLongBe(buf, 2), payloadLen);
    }

    /**
     * Masks (or unmasks — the cipher is symmetric) a copy of {@code payload}.
     * Mirrors {@code maskPayload} in server.go.
     */
    public static byte[] mask(byte[] payload, byte[] sessionId, int code, long sequence, int direction) {
        if (payload == null) return null;
        byte[] out = payload.clone();
        maskInPlace(out, 0, out.length, sessionId, code, sequence, direction);
        return out;
    }

    /** In-place variant of {@link #mask(byte[], byte[], int, long, int)}. */
    public static void maskInPlace(byte[] payload, int offset, int length,
                                   byte[] sessionId, int code, long sequence, int direction) {
        if (payload == null || length <= 0) return;
        if (sessionId == null || sessionId.length != SESSION_ID_SIZE) {
            throw new IllegalArgumentException("sessionId must be 16 bytes");
        }
        MessageDigest sha256 = newSha256();
        byte[] seed = new byte[30];
        System.arraycopy(sessionId, 0, seed, 0, SESSION_ID_SIZE);
        seed[16] = (byte) code;
        putLongBe(seed, 17, sequence);
        seed[25] = (byte) direction;
        for (int blockStart = 0; blockStart < length; blockStart += 32) {
            putIntBe(seed, 26, blockStart / 32);
            sha256.update(seed);
            byte[] block = sha256.digest();
            int chunk = Math.min(32, length - blockStart);
            for (int i = 0; i < chunk; i++) {
                payload[offset + blockStart + i] ^= block[i];
            }
        }
    }

    /** Splits a PollData payload into its length-prefixed download frames. */
    public static byte[][] splitPollData(byte[] framed) throws IOException {
        if (framed == null || framed.length == 0) return new byte[0][];
        java.util.ArrayList<byte[]> frames = new java.util.ArrayList<>();
        int pos = 0;
        while (pos < framed.length) {
            if (pos + 4 > framed.length) {
                throw new IOException("truncated HCR poll frame length");
            }
            int length = getIntBe(framed, pos);
            pos += 4;
            if (length < 0 || length > MAX_DOWNLOAD_FRAME || pos + length > framed.length) {
                throw new IOException("invalid HCR poll frame length: " + length);
            }
            byte[] frame = new byte[length];
            System.arraycopy(framed, pos, frame, 0, length);
            frames.add(frame);
            pos += length;
        }
        return frames.toArray(new byte[0][]);
    }

    /** 2-byte big-endian maxChunks payload of a Poll request. */
    public static byte[] encodePollPayload(int maxChunks) {
        if (maxChunks < 1 || maxChunks > 32) {
            throw new IllegalArgumentException("maxChunks out of range: " + maxChunks);
        }
        return new byte[]{(byte) ((maxChunks >>> 8) & 0xFF), (byte) (maxChunks & 0xFF)};
    }

    /** Validates a Connect Ok token: 32 bytes, first 16 equal to the SessionID. */
    public static boolean isValidConnectToken(byte[] token, byte[] sessionId) {
        if (token == null || token.length != AUTH_KEY_SIZE) return false;
        if (sessionId == null || sessionId.length != SESSION_ID_SIZE) return false;
        for (int i = 0; i < SESSION_ID_SIZE; i++) {
            if (token[i] != sessionId[i]) return false;
        }
        return true;
    }

    /** Reads exactly {@code length} bytes or throws. */
    public static byte[] readFully(InputStream in, int length) throws IOException {
        byte[] buf = new byte[length];
        int offset = 0;
        while (offset < length) {
            int count = in.read(buf, offset, length - offset);
            if (count < 0) throw new EOFException("unexpected end of HCR stream");
            offset += count;
        }
        return buf;
    }

    public static RequestHeader readRequestHeader(InputStream in) throws IOException {
        return decodeRequestHeader(readFully(in, REQUEST_HEADER_SIZE));
    }

    public static ResponseHeader readResponseHeader(InputStream in) throws IOException {
        return decodeResponseHeader(readFully(in, RESPONSE_HEADER_SIZE));
    }

    /** Writes the whole array, looping on short writes. */
    public static void writeFully(OutputStream out, byte[] data) throws IOException {
        writeFully(out, data, 0, data.length);
    }

    public static void writeFully(OutputStream out, byte[] data, int offset, int length) throws IOException {
        int written = 0;
        while (written < length) {
            out.write(data, offset + written, length - written);
            // OutputStream.write(byte[], int, int) either writes everything or
            // throws; the loop only guards OutputStream implementations with
            // short-write semantics.
            written = length;
        }
    }

    static MessageDigest newSha256() {
        try {
            return MessageDigest.getInstance("SHA-256");
        } catch (NoSuchAlgorithmException impossible) {
            throw new IllegalStateException(impossible);
        }
    }

    static void putLongBe(byte[] buf, int offset, long value) {
        for (int i = 7; i >= 0; i--) {
            buf[offset + i] = (byte) (value & 0xFF);
            value >>>= 8;
        }
    }

    static void putIntBe(byte[] buf, int offset, int value) {
        buf[offset] = (byte) ((value >>> 24) & 0xFF);
        buf[offset + 1] = (byte) ((value >>> 16) & 0xFF);
        buf[offset + 2] = (byte) ((value >>> 8) & 0xFF);
        buf[offset + 3] = (byte) (value & 0xFF);
    }

    static long getLongBe(byte[] buf, int offset) {
        long value = 0;
        for (int i = 0; i < 8; i++) {
            value = (value << 8) | (buf[offset + i] & 0xFF);
        }
        return value;
    }

    static int getIntBe(byte[] buf, int offset) {
        return ((buf[offset] & 0xFF) << 24)
                | ((buf[offset + 1] & 0xFF) << 16)
                | ((buf[offset + 2] & 0xFF) << 8)
                | (buf[offset + 3] & 0xFF);
    }
}
