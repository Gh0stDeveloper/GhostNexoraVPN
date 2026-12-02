package com.ghostnexora.vpn.tunnel.openvpn;

import java.util.Arrays;

/**
 * Decompressors for the data channel compression used by OpenVPN servers:
 * LZO1X (comp-lzo) and the LZ4 block format (compress lz4 / lz4-v2).
 *
 * <p>The client never compresses what it sends (uncompressed framing is always
 * valid); it only decompresses what the server sends. Both decoders check every
 * bound and return null on malformed input instead of throwing.</p>
 */
final class OvpnCompression {
    static final int MAX_OUTPUT = 65_536;

    private OvpnCompression() {
    }

    /** LZO1X decompression (the format produced by lzo1x_1_compress). */
    static byte[] lzo(byte[] in, int offset, int length) {
        byte[] out = new byte[MAX_OUTPUT];
        int ip = offset;
        int end = offset + length;
        int op = 0;
        int state = 0;
        try {
            if (ip >= end) return null;
            int first = in[ip] & 0xFF;
            if (first > 17) {
                ip++;
                int count = first - 17;
                if (count < 4) {
                    state = count;
                } else {
                    state = 4;
                }
                if (ip + count > end || op + count > out.length) return null;
                System.arraycopy(in, ip, out, op, count);
                ip += count;
                op += count;
            }
            while (ip < end) {
                int instruction = in[ip++] & 0xFF;
                int matchLength;
                int distance;
                int next;
                if (instruction < 16) {
                    if (state == 0) {
                        // Long literal run.
                        int count;
                        if (instruction != 0) {
                            count = instruction + 3;
                        } else {
                            int extra = 0;
                            while (in[ip] == 0) {
                                extra += 255;
                                ip++;
                            }
                            count = 15 + extra + (in[ip++] & 0xFF) + 3;
                        }
                        if (ip + count > end || op + count > out.length) return null;
                        System.arraycopy(in, ip, out, op, count);
                        ip += count;
                        op += count;
                        state = 4;
                        continue;
                    }
                    int high = in[ip++] & 0xFF;
                    if (state == 4) {
                        matchLength = 3;
                        distance = (high << 2) + ((instruction >>> 2) & 3) + 2049;
                    } else {
                        matchLength = 2;
                        distance = (high << 2) + ((instruction >>> 2) & 3) + 1;
                    }
                    next = instruction & 3;
                } else if (instruction < 32) {
                    int count = instruction & 7;
                    if (count == 0) {
                        int extra = 0;
                        while (in[ip] == 0) {
                            extra += 255;
                            ip++;
                        }
                        count = 7 + extra + (in[ip++] & 0xFF);
                    }
                    matchLength = count + 2;
                    int value = (in[ip] & 0xFF) | ((in[ip + 1] & 0xFF) << 8);
                    ip += 2;
                    distance = 16384 + ((instruction & 8) << 11) + (value >>> 2);
                    next = value & 3;
                    if (distance == 16384) {
                        // End of stream marker.
                        return op == 0 ? new byte[0] : Arrays.copyOf(out, op);
                    }
                } else if (instruction < 64) {
                    int count = instruction & 31;
                    if (count == 0) {
                        int extra = 0;
                        while (in[ip] == 0) {
                            extra += 255;
                            ip++;
                        }
                        count = 31 + extra + (in[ip++] & 0xFF);
                    }
                    matchLength = count + 2;
                    int value = (in[ip] & 0xFF) | ((in[ip + 1] & 0xFF) << 8);
                    ip += 2;
                    distance = (value >>> 2) + 1;
                    next = value & 3;
                } else if (instruction < 128) {
                    matchLength = 3 + ((instruction >>> 5) & 1);
                    distance = ((in[ip++] & 0xFF) << 3) + ((instruction >>> 2) & 7) + 1;
                    next = instruction & 3;
                } else {
                    matchLength = 5 + ((instruction >>> 5) & 3);
                    distance = ((in[ip++] & 0xFF) << 3) + ((instruction >>> 2) & 7) + 1;
                    next = instruction & 3;
                }
                if (distance > op || op + matchLength > out.length) return null;
                for (int i = 0; i < matchLength; i++) {
                    out[op] = out[op - distance];
                    op++;
                }
                state = next;
                if (next > 0) {
                    if (ip + next > end || op + next > out.length) return null;
                    System.arraycopy(in, ip, out, op, next);
                    ip += next;
                    op += next;
                }
            }
            return null; // missing end marker
        } catch (ArrayIndexOutOfBoundsException malformed) {
            return null;
        }
    }

    /** LZ4 block decompression (no frame header). */
    static byte[] lz4(byte[] in, int offset, int length) {
        byte[] out = new byte[MAX_OUTPUT];
        int ip = offset;
        int end = offset + length;
        int op = 0;
        try {
            while (ip < end) {
                int token = in[ip++] & 0xFF;
                int literals = token >>> 4;
                if (literals == 15) {
                    int add;
                    do {
                        add = in[ip++] & 0xFF;
                        literals += add;
                    } while (add == 255);
                }
                if (ip + literals > end || op + literals > out.length) return null;
                System.arraycopy(in, ip, out, op, literals);
                ip += literals;
                op += literals;
                if (ip >= end) break; // the last sequence carries only literals
                int distance = (in[ip] & 0xFF) | ((in[ip + 1] & 0xFF) << 8);
                ip += 2;
                if (distance == 0 || distance > op) return null;
                int matchLength = token & 15;
                if (matchLength == 15) {
                    int add;
                    do {
                        add = in[ip++] & 0xFF;
                        matchLength += add;
                    } while (add == 255);
                }
                matchLength += 4;
                if (op + matchLength > out.length) return null;
                for (int i = 0; i < matchLength; i++) {
                    out[op] = out[op - distance];
                    op++;
                }
            }
            return Arrays.copyOf(out, op);
        } catch (ArrayIndexOutOfBoundsException malformed) {
            return null;
        }
    }
}
