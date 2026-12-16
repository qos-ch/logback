/*
 * Logback: the reliable, generic, fast and flexible logging framework.
 * Copyright (C) 1999-2026, QOS.ch. All rights reserved.
 *
 * This program and the accompanying materials are dual-licensed under
 * either the terms of the Eclipse Public License v2.0 as published by
 * the Eclipse Foundation
 *
 *   or (per the licensee's choosing)
 *
 * under the terms of the GNU Lesser General Public License version 2.1
 * as published by the Free Software Foundation.
 */
package ch.qos.logback.classic.kryo;

import ch.qos.logback.core.kryo.Crc15;

/**
 * V6 record framing.
 *
 * <pre>
 *   header (8 bytes): 'S' 'T' 'W' 'D'  version=6  flags  seed_hi  seed_lo
 *
 *   frame:  byte 0:  1 | crc[14..8]
 *           byte 1:  crc[7..0]
 *           then:    unsigned varint length
 *           then:    payload[length]
 * </pre>
 *
 * <p>The top bit of byte 0 marks a frame, so byte 0 is never {@code 'S'} (0x53) and a frame
 * can never be taken for a header. A frame of length 0 is a CLOSE; an EVENT payload is never
 * empty.
 *
 * <p>The CRC is a {@link Crc15} over the length bytes and the whole payload. Its initial value
 * is the 15-bit seed of the header that opened the epoch, drawn at random by the encoder for
 * each header. Frames of another epoch therefore fail the CRC whenever the two seeds differ:
 * after a torn write has swallowed a header, the frames that follow are rejected instead of
 * being decoded with the state of the wrong epoch. The top bit of {@code seed_hi} is reserved,
 * written as 0 and ignored when read.
 */
public final class StreamFrameV6 {

    /** Size of a V6 stream header: magic (4) + version (1) + flags (1) + seed (2). */
    public static final int HEADER_SIZE = 8;

    /** Top bit of byte 0, set in every frame. */
    public static final int MARKER = 0x80;

    /** 15-bit CRC seed carried by the header. */
    public static final int SEED_MASK = Crc15.MASK;

    /** 2 marker/CRC bytes + at most 3 varint bytes (covers {@link KryoEncoder#MAX_BUFFER_SIZE}). */
    public static final int MAX_PREFIX = 5;

    private StreamFrameV6() {
    }

    public static boolean isFrameStart(int b0) {
        return (b0 & MARKER) != 0;
    }

    /** The CRC seed of a V6 header. */
    public static int seedOf(byte[] header) {
        return ((header[6] & 0x7F) << 8) | (header[7] & 0xFF);
    }

    public static int computeCrc(int seed, byte[] lenBuf, int lenOff, int lenLen,
                                 byte[] payload, int off, int len) {
        Crc15 crc = new Crc15(seed);
        crc.update(lenBuf, lenOff, lenLen);
        if (len > 0) {
            crc.update(payload, off, len);
        }
        return crc.getValue();
    }

    /** The CRC stored in the first two bytes of a frame. */
    public static int crcOf(int b0, int b1) {
        return ((b0 & 0x7F) << 8) | (b1 & 0xFF);
    }

    public static boolean crcMatches(int seed, int b0, int b1, byte[] lenBytes,
                                     byte[] payload, int off, int len) {
        return crcOf(b0, b1) == computeCrc(seed, lenBytes, 0, lenBytes.length, payload, off, len);
    }

    /**
     * Writes the EVENT prefix immediately before {@code dest[payloadOff]}. Payload bytes
     * must already occupy {@code dest[payloadOff .. payloadOff + payloadLen)}.
     *
     * @return prefix length in bytes (3–5)
     */
    public static int writeEventPrefix(byte[] dest, int payloadOff, int payloadLen, int seed) {
        if (payloadLen < 1 || payloadLen > KryoEncoder.MAX_BUFFER_SIZE) {
            throw new IllegalArgumentException("bad EVENT payload length: " + payloadLen);
        }
        int varintLen = StreamFrameV5.unsignedVarIntSize(payloadLen);
        int prefixLen = 2 + varintLen;
        if (payloadOff < prefixLen) {
            throw new IllegalArgumentException("payloadOff " + payloadOff + " < prefix " + prefixLen);
        }
        int p = payloadOff - prefixLen;
        StreamFrameV5.writeUnsignedVarInt(dest, p + 2, payloadLen);
        int crc = computeCrc(seed, dest, p + 2, varintLen, dest, payloadOff, payloadLen);
        dest[p] = (byte) (MARKER | (crc >>> 8));
        dest[p + 1] = (byte) crc;
        return prefixLen;
    }

    public static byte[] wrapEvent(byte[] payload, int seed) {
        if (payload == null) {
            throw new IllegalArgumentException("payload cannot be null");
        }
        byte[] out = new byte[MAX_PREFIX + payload.length];
        System.arraycopy(payload, 0, out, MAX_PREFIX, payload.length);
        int prefixLen = writeEventPrefix(out, MAX_PREFIX, payload.length, seed);
        return java.util.Arrays.copyOfRange(out, MAX_PREFIX - prefixLen, out.length);
    }

    /** The 3-byte CLOSE frame of the epoch opened with {@code seed}. */
    public static byte[] closeCode(int seed) {
        byte[] out = new byte[3]; // out[2] == 0: length 0
        int crc = computeCrc(seed, out, 2, 1, out, 0, 0);
        out[0] = (byte) (MARKER | (crc >>> 8));
        out[1] = (byte) crc;
        return out;
    }
}
