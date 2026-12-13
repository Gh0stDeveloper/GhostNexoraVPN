package com.ghostnexora.vpn.tunnel;

import java.io.EOFException;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.security.MessageDigest;
import java.security.SecureRandom;

/**
 * BHTTP wire framing.
 *
 * <p>Verified against the open DragonCore panel code:
 * {@code DragonCoreNEWCLI internal/bhttp/protocol.go} (frame format and
 * {@code Crypt}), {@code internal/bhttp/server.go} (probe, lane attach and
 * request handling) and {@code internal/bhttp/session.go} (upload/download
 * sequencing).
 *
 * <p>Request header, 29 bytes fixed:
 * <pre>
 * [0]     Mode (uint8): 0=Probe, 1=Upload, 2=Download, 3=Batch, 4=ACK, 5=Lane
 * [1:17]  SessionID (16 bytes, client-chosen)
 * [17:25] Seq (uint64 big-endian)
 * [25:29] Value (uint32 big-endian)
 * [29:]   Payload (absent for Download and ACK)
 * </pre>
 * For Upload, Batch, Probe and Lane, Value is the payload length (max
 * 524288) and the payload follows, encrypted with {@link #crypt}. For
 * Download, Value is a size hint and no payload follows. For ACK, Value is
 * unused and no payload follows.
 *
 * <p>Responses:
 * <ul>
 *   <li>Status: [0] status (0=Ok, 1=Error, 2=Data), [1:5] uint32 big-endian
 *       length of the body, [5:] body. Probe and lane-welcome bodies are
 *       encrypted with {@code Crypt(..., response=true)}; upload/ACK status
 *       bodies are raw (v2 upload ACKs carry a raw 9-byte body:
 *       [0] committed flag, [1:9] highest committed upload sequence).</li>
 *   <li>Download: [0] status 2, [1:5] uint32 big-endian (4 + encrypted
 *       length), [5:9] uint32 big-endian plaintext length, [9:] encrypted
 *       payload, encrypted with the request's mode and sequence.</li>
 * </ul>
 *
 * <p>{@code Crypt} is a symmetric SHA-256 CTR-style stream cipher. Seed, 26
 * bytes: SessionID [0:16], Mode [16], Seq big-endian [17:25], Response flag
 * [25] (0 = request, 1 = response). Each 32-byte block is XORed with
 * SHA-256(seed + uint32 big-endian block counter [26:30]).
 *
 * <p>Probe handshakes (server.go {@code handleProbeLimit}):
 * <ul>
 *   <li>BHP2 (v2 capability): 10-byte plaintext {@code "BHP2" + 0x02 + 5 zero
 *       bytes}. The Ok body decrypts to 14 bytes: {@code "BHP2" + 0x02 +
 *       zero + uint32 features + uint32 maxLanes}. Features: 1=lanes,
 *       2=resume, 4=ack.</li>
 *   <li>BHP1 (v1 profile): 10-byte plaintext {@code "BHP1" + 0x01 + submode +
 *       uint32 parameter}. This client probes with submode Upload (1) and
 *       parameter 10. The Ok body decrypts to the same 10 bytes. A probe
 *       runs on its own short connection: the server answers it and the
 *       connection ends.</li>
 * </ul>
 *
 * <p>v2 lanes (server.go {@code attachLane}): a Lane frame whose encrypted
 * 12-byte payload is {@code "BLN2" + 0x02 + role + uint16 flags + uint32
 * laneId}. Roles: 1=upload, 2=download, 3=duplex. Flags bit 0 = require
 * resume of an existing session. The Ok body decrypts to 18 bytes:
 * {@code "BOK2" + 0x02 + resumed flag + uint32 features + uint64
 * (committed upload sequence + 1, or 0 when nothing is committed)}.
 * An upload lane only accepts Upload frames afterwards; a download lane only
 * Download, Batch and ACK.
 *
 * <p>Sequencing (session.go):
 * <ul>
 *   <li>Upload Sequence is the ordinal packet index starting at 0. An empty
 *       Upload with Seq 0 opens the target (v1 only — v2 opens it when the
 *       lane attaches) and does not consume an index. Out-of-order frames
 *       are buffered and committed in order.</li>
 *   <li>Download Sequence is the ordinal frame index starting at 0. A
 *       Download request returns one chunk (up to the Value hint, at most
 *       65536 bytes per server read); a Batch request carries an encrypted
 *       6-byte payload (uint32 limit, uint16 count) and returns one download
 *       response per chunk, with Sequence {@code reqSeq + offset}. ACK frees
 *       every download frame with Seq &lt;= the acked Sequence.</li>
 * </ul>
 *
 * <p>JTHCP: the reference client exposes a "Modo JTHCP (bhttpMode)" switch,
 * but the string {@code JTHCP} (and any {@code bhttpMode} field) appears
 * nowhere in the DragonCore server sources read for this implementation, so
 * no wire mapping for it is verified. The flag is accepted by the options
 * and passed into the framing builders as a parameter so a future verified
 * mapping has a place to plug in; the builders currently do not emit any
 * byte for it and the wire format is exactly the documented one. Do not
 * invent a placement for it without a server-side reference.
 *
 * <p>This class is pure Java with no Android dependency so the framing can be
 * unit-tested on the JVM.
 */
public final class BhttpFraming {
    public static final int HEADER_SIZE = 29;
    public static final int MAX_PAYLOAD = 524288;
    public static final int MAX_DOWNLOAD_SIZE = 524284;
    /** Server-side read buffer per target read; also the Batch/Download limit used here. */
    public static final int DOWNLOAD_CHUNK = 65536;
    public static final int SESSION_ID_SIZE = 16;

    public static final int MODE_PROBE = 0;
    public static final int MODE_UPLOAD = 1;
    public static final int MODE_DOWNLOAD = 2;
    public static final int MODE_BATCH = 3;
    public static final int MODE_ACK = 4;
    public static final int MODE_LANE = 5;

    public static final int STATUS_OK = 0;
    public static final int STATUS_ERROR = 1;
    public static final int STATUS_DATA = 2;

    public static final int V2_VERSION = 2;
    public static final int V2_FEATURE_LANES = 1;
    public static final int V2_FEATURE_RESUME = 1 << 1;
    public static final int V2_FEATURE_ACK = 1 << 2;
    public static final int V2_MAX_LANES = 128;

    public static final int LANE_UPLOAD = 1;
    public static final int LANE_DOWNLOAD = 2;
    public static final int LANE_DUPLEX = 3;

    private BhttpFraming() {
    }

    /** Decoded 29-byte BHTTP request header (payload not included). */
    public static final class RequestHeader {
        public final int mode;
        public final byte[] sessionId;
        public final long sequence;
        public final int value;

        RequestHeader(int mode, byte[] sessionId, long sequence, int value) {
            this.mode = mode;
            this.sessionId = sessionId;
            this.sequence = sequence;
            this.value = value;
        }
    }

    /** Decoded 5-byte status response header (body not included). */
    public static final class StatusResponse {
        public final int status;
        public final byte[] body;

        StatusResponse(int status, byte[] body) {
            this.status = status;
            this.body = body;
        }
    }

    /** Decoded download response: plaintext length plus decrypted payload. */
    public static final class DownloadResponse {
        public final int plainLength;
        public final byte[] data;

        DownloadResponse(int plainLength, byte[] data) {
            this.plainLength = plainLength;
            this.data = data;
        }
    }

    /** Parsed BHP2 capability response. */
    public static final class Bhp2Capability {
        public final int features;
        public final int maxLanes;

        Bhp2Capability(int features, int maxLanes) {
            this.features = features;
            this.maxLanes = maxLanes;
        }

        public boolean supportsLanes() {
            return (features & V2_FEATURE_LANES) != 0;
        }
    }

    /** Parsed BOK2 lane-welcome response. */
    public static final class LaneWelcome {
        public final boolean resumed;
        public final int features;
        /** Highest committed upload sequence + 1, or 0 when nothing is committed. */
        public final long nextUploadSequence;

        LaneWelcome(boolean resumed, int features, long nextUploadSequence) {
            this.resumed = resumed;
            this.features = features;
            this.nextUploadSequence = nextUploadSequence;
        }
    }

    public static byte[] newSessionId() {
        byte[] bytes = new byte[SESSION_ID_SIZE];
        new SecureRandom().nextBytes(bytes);
        return bytes;
    }

    /**
     * Symmetric stream cipher from protocol.go {@code Crypt}. Returns a new
     * array; the input is left untouched.
     */
    public static byte[] crypt(byte[] data, byte[] sessionId, int mode, long seq, boolean response) {
        if (data == null || data.length == 0) return new byte[0];
        if (sessionId == null || sessionId.length != SESSION_ID_SIZE) {
            throw new IllegalArgumentException("sessionId must be 16 bytes");
        }
        MessageDigest sha256 = HcrFraming.newSha256();
        byte[] seed = new byte[26];
        System.arraycopy(sessionId, 0, seed, 0, SESSION_ID_SIZE);
        seed[16] = (byte) mode;
        HcrFraming.putLongBe(seed, 17, seq);
        seed[25] = (byte) (response ? 1 : 0);
        byte[] blockInput = new byte[30];
        System.arraycopy(seed, 0, blockInput, 0, 26);
        byte[] out = new byte[data.length];
        for (int offset = 0; offset < data.length; offset += 32) {
            HcrFraming.putIntBe(blockInput, 26, offset / 32);
            sha256.update(blockInput);
            byte[] key = sha256.digest();
            int chunk = Math.min(32, data.length - offset);
            for (int i = 0; i < chunk; i++) {
                out[offset + i] = (byte) (data[offset + i] ^ key[i]);
            }
        }
        return out;
    }

    /** Serializes a 29-byte request header plus its (already encrypted) payload. */
    public static byte[] encodeRequest(int mode, byte[] sessionId, long seq, int value, byte[] payload) {
        if (mode < MODE_PROBE || mode > MODE_LANE) {
            throw new IllegalArgumentException("mode out of range: " + mode);
        }
        if (sessionId == null || sessionId.length != SESSION_ID_SIZE) {
            throw new IllegalArgumentException("sessionId must be 16 bytes");
        }
        int payloadLen = payload == null ? 0 : payload.length;
        if (mode != MODE_DOWNLOAD && mode != MODE_ACK && payloadLen > MAX_PAYLOAD) {
            throw new IllegalArgumentException("payload too large: " + payloadLen);
        }
        byte[] frame = new byte[HEADER_SIZE + payloadLen];
        frame[0] = (byte) mode;
        System.arraycopy(sessionId, 0, frame, 1, SESSION_ID_SIZE);
        HcrFraming.putLongBe(frame, 17, seq);
        HcrFraming.putIntBe(frame, 25, value);
        if (payloadLen > 0) {
            System.arraycopy(payload, 0, frame, HEADER_SIZE, payloadLen);
        }
        return frame;
    }

    /** Parses and validates a 29-byte request header. */
    public static RequestHeader decodeRequestHeader(byte[] buf) throws IOException {
        if (buf == null || buf.length < HEADER_SIZE) {
            throw new EOFException("short BHTTP request header");
        }
        int mode = buf[0] & 0xFF;
        if (mode > MODE_LANE) {
            throw new IOException("unknown BHTTP mode: " + mode);
        }
        byte[] sessionId = new byte[SESSION_ID_SIZE];
        System.arraycopy(buf, 1, sessionId, 0, SESSION_ID_SIZE);
        return new RequestHeader(mode, sessionId, HcrFraming.getLongBe(buf, 17), HcrFraming.getIntBe(buf, 25));
    }

    /** Reads one status response (5-byte header + body). */
    public static StatusResponse readStatusResponse(InputStream in) throws IOException {
        byte[] header = HcrFraming.readFully(in, 5);
        int status = header[0] & 0xFF;
        if (status > STATUS_DATA) {
            throw new IOException("invalid BHTTP status: " + status);
        }
        int length = HcrFraming.getIntBe(header, 1);
        if (length < 0 || length > MAX_PAYLOAD) {
            throw new IOException("invalid BHTTP status length: " + length);
        }
        return new StatusResponse(status, HcrFraming.readFully(in, length));
    }

    /**
     * Reads one download response and decrypts its payload with the
     * requesting mode and sequence.
     */
    public static DownloadResponse readDownloadResponse(InputStream in, byte[] sessionId,
                                                        int mode, long seq) throws IOException {
        byte[] header = HcrFraming.readFully(in, 5);
        int status = header[0] & 0xFF;
        if (status != STATUS_DATA) {
            throw new IOException("expected BHTTP download data, got status: " + status);
        }
        int total = HcrFraming.getIntBe(header, 1);
        if (total < 4 || total - 4 > MAX_DOWNLOAD_SIZE) {
            throw new IOException("invalid BHTTP download length: " + total);
        }
        byte[] body = HcrFraming.readFully(in, total);
        int plainLength = HcrFraming.getIntBe(body, 0);
        byte[] encrypted = new byte[total - 4];
        System.arraycopy(body, 4, encrypted, 0, encrypted.length);
        byte[] data = crypt(encrypted, sessionId, mode, seq, true);
        if (data.length != plainLength) {
            throw new IOException("BHTTP download length mismatch: " + data.length + " != " + plainLength);
        }
        return new DownloadResponse(plainLength, data);
    }

    /**
     * 10-byte BHP2 probe plaintext: "BHP2" + version 2 + 5 zero bytes.
     *
     * @param jthcp JTHCP mode switch, passed through for a future verified
     *              mapping. It currently changes no byte on the wire: no
     *              reference for it exists in the DragonCore server sources.
     */
    public static byte[] buildBhp2ProbePayload(boolean jthcp) {
        byte[] probe = new byte[10];
        probe[0] = 'B';
        probe[1] = 'H';
        probe[2] = 'P';
        probe[3] = '2';
        probe[4] = (byte) V2_VERSION;
        return probe;
    }

    /** Parses a decrypted BHP2 capability body (14 bytes). */
    public static Bhp2Capability parseBhp2Response(byte[] clear) throws IOException {
        if (clear == null || clear.length != 14
                || clear[0] != 'B' || clear[1] != 'H' || clear[2] != 'P' || clear[3] != '2'
                || (clear[4] & 0xFF) != V2_VERSION) {
            throw new IOException("invalid BHP2 capability response");
        }
        return new Bhp2Capability(HcrFraming.getIntBe(clear, 6), HcrFraming.getIntBe(clear, 10));
    }

    /**
     * 10-byte BHP1 probe plaintext for submode Upload with parameter 10:
     * "BHP1" + 0x01 + submode + uint32 parameter.
     *
     * @param jthcp JTHCP mode switch, passed through for a future verified
     *              mapping. It currently changes no byte on the wire.
     */
    public static byte[] buildBhp1ProbePayload(boolean jthcp) {
        byte[] probe = new byte[10];
        probe[0] = 'B';
        probe[1] = 'H';
        probe[2] = 'P';
        probe[3] = '1';
        probe[4] = 1;
        probe[5] = (byte) MODE_UPLOAD;
        HcrFraming.putIntBe(probe, 6, 10);
        return probe;
    }

    /** Validates a decrypted BHP1 probe response against the probe sent. */
    public static boolean isValidBhp1Response(byte[] clear, boolean jthcp) {
        if (clear == null || clear.length != 10) return false;
        byte[] expected = buildBhp1ProbePayload(jthcp);
        for (int i = 0; i < 10; i++) {
            if (clear[i] != expected[i]) return false;
        }
        return true;
    }

    /**
     * 12-byte lane-hello plaintext: "BLN2" + version 2 + role + uint16 flags
     * + uint32 laneId. Flags bit 0 requests resume of an existing session.
     *
     * @param jthcp JTHCP mode switch, passed through for a future verified
     *              mapping. It currently changes no byte on the wire.
     */
    public static byte[] buildLaneHello(int role, boolean requireResume, int laneId, boolean jthcp) {
        if (role != LANE_UPLOAD && role != LANE_DOWNLOAD && role != LANE_DUPLEX) {
            throw new IllegalArgumentException("invalid lane role: " + role);
        }
        byte[] hello = new byte[12];
        hello[0] = 'B';
        hello[1] = 'L';
        hello[2] = 'N';
        hello[3] = '2';
        hello[4] = (byte) V2_VERSION;
        hello[5] = (byte) role;
        hello[6] = 0;
        hello[7] = (byte) (requireResume ? 1 : 0);
        HcrFraming.putIntBe(hello, 8, laneId);
        return hello;
    }

    /** Parses a decrypted BOK2 lane-welcome body (18 bytes). */
    public static LaneWelcome parseLaneWelcome(byte[] clear) throws IOException {
        if (clear == null || clear.length != 18
                || clear[0] != 'B' || clear[1] != 'O' || clear[2] != 'K' || clear[3] != '2'
                || (clear[4] & 0xFF) != V2_VERSION) {
            throw new IOException("invalid BOK2 lane welcome");
        }
        return new LaneWelcome(
                clear[5] != 0,
                HcrFraming.getIntBe(clear, 6),
                HcrFraming.getLongBe(clear, 10));
    }

    /** 6-byte Batch request plaintext: uint32 limit + uint16 count. */
    public static byte[] buildBatchPayload(int limit, int count) {
        if (limit < 1 || limit > MAX_DOWNLOAD_SIZE) {
            throw new IllegalArgumentException("batch limit out of range: " + limit);
        }
        if (count < 1 || count > 256) {
            throw new IllegalArgumentException("batch count out of range: " + count);
        }
        byte[] payload = new byte[6];
        HcrFraming.putIntBe(payload, 0, limit);
        payload[4] = (byte) ((count >>> 8) & 0xFF);
        payload[5] = (byte) (count & 0xFF);
        return payload;
    }

    /**
     * Parses a raw 9-byte v2 upload ACK body: [0] committed flag,
     * [1:9] highest committed upload sequence. Returns -1 when the server
     * has not committed anything yet.
     */
    public static long parseUploadAck(byte[] body) throws IOException {
        if (body == null || body.length != 9) {
            throw new IOException("invalid BHTTP v2 upload ACK length: " + (body == null ? -1 : body.length));
        }
        if (body[0] == 0) return -1;
        return HcrFraming.getLongBe(body, 1);
    }

    /** Writes the whole array. */
    public static void writeFully(OutputStream out, byte[] data) throws IOException {
        out.write(data);
    }
}
