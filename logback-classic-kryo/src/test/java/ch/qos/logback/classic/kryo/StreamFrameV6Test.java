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

import org.junit.jupiter.api.Test;

import java.util.Arrays;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

public class StreamFrameV6Test {

    static final int SEED = 0x2A5C;

    private static byte[] payload(int len) {
        byte[] p = new byte[len];
        for (int i = 0; i < len; i++) {
            p[i] = (byte) (i * 31 + 7);
        }
        return p;
    }

    private static boolean matches(byte[] framed, int seed) {
        return matches(framed, seed, framed.length - 2 - payloadLength(framed));
    }

    /** Checks the CRC with the frame split as the undamaged frame was. */
    private static boolean matches(byte[] framed, int seed, int varintLen) {
        byte[] lenBytes = Arrays.copyOfRange(framed, 2, 2 + varintLen);
        byte[] payload = Arrays.copyOfRange(framed, 2 + varintLen, framed.length);
        return StreamFrameV6.crcMatches(seed, framed[0] & 0xFF, framed[1] & 0xFF, lenBytes, payload, 0, payload.length);
    }

    private static int payloadLength(byte[] framed) {
        int result = 0;
        int shift = 0;
        int i = 2;
        while (true) {
            int b = framed[i++] & 0xFF;
            result |= (b & 0x7F) << shift;
            if ((b & 0x80) == 0) {
                return result;
            }
            shift += 7;
        }
    }

    @Test
    public void eventRoundTrip() {
        byte[] p = payload(40);
        byte[] framed = StreamFrameV6.wrapEvent(p, SEED);
        assertEquals(2 + 1 + p.length, framed.length);
        assertTrue(StreamFrameV6.isFrameStart(framed[0] & 0xFF));
        assertEquals(p.length, payloadLength(framed));
        assertTrue(matches(framed, SEED));
    }

    @Test
    public void prefixSizes() {
        assertEquals(3 + 127, StreamFrameV6.wrapEvent(payload(127), SEED).length);
        assertEquals(4 + 128, StreamFrameV6.wrapEvent(payload(128), SEED).length);
    }

    @Test
    public void writeEventPrefixInPlaceMatchesWrap() {
        byte[] p = payload(300);
        byte[] buf = new byte[StreamFrameV6.MAX_PREFIX + p.length];
        System.arraycopy(p, 0, buf, StreamFrameV6.MAX_PREFIX, p.length);
        int prefixLen = StreamFrameV6.writeEventPrefix(buf, StreamFrameV6.MAX_PREFIX, p.length, SEED);
        byte[] inPlace = Arrays.copyOfRange(buf, StreamFrameV6.MAX_PREFIX - prefixLen, buf.length);
        assertArrayEquals(StreamFrameV6.wrapEvent(p, SEED), inPlace);
    }

    @Test
    public void emptyEventPayloadIsRejected() {
        assertThrows(IllegalArgumentException.class, () -> StreamFrameV6.wrapEvent(new byte[0], SEED));
    }

    /** Unlike V5, the CRC covers the whole payload: every single-bit error is detected. */
    @Test
    public void everySingleBitErrorIsDetected() {
        byte[] framed = StreamFrameV6.wrapEvent(payload(200), SEED);
        int varintLen = framed.length - 2 - 200;
        for (int i = 0; i < framed.length; i++) {
            for (int bit = 0; bit < 8; bit++) {
                if (i == 0 && bit == 7) {
                    continue; // the marker bit is checked on its own, not by the CRC
                }
                byte[] damaged = framed.clone();
                damaged[i] ^= (byte) (1 << bit);
                assertFalse(matches(damaged, SEED, varintLen), "byte " + i + " bit " + bit);
            }
        }
    }

    /** A frame fails the CRC under every seed but its own. */
    @Test
    public void everyOtherSeedIsRejected() {
        byte[] framed = StreamFrameV6.wrapEvent(payload(50), SEED);
        for (int seed = 0; seed <= StreamFrameV6.SEED_MASK; seed++) {
            assertEquals(seed == SEED, matches(framed, seed), "seed " + seed);
        }
    }

    @Test
    public void closeCode() {
        byte[] close = StreamFrameV6.closeCode(SEED);
        assertEquals(3, close.length);
        assertTrue(StreamFrameV6.isFrameStart(close[0] & 0xFF));
        assertEquals(0, close[2]);
        assertTrue(StreamFrameV6.crcMatches(SEED, close[0] & 0xFF, close[1] & 0xFF,
                new byte[]{0}, new byte[0], 0, 0));
        assertFalse(StreamFrameV6.crcMatches(SEED + 1, close[0] & 0xFF, close[1] & 0xFF,
                new byte[]{0}, new byte[0], 0, 0));
        assertFalse(StreamFrameV5.isStreamHeader(close));
    }

    @Test
    public void frameNeverStartsLikeAHeaderOrZeroFill() {
        for (int seed = 0; seed <= StreamFrameV6.SEED_MASK; seed += 97) {
            byte[] close = StreamFrameV6.closeCode(seed);
            assertTrue((close[0] & 0xFF) >= 0x80);
            byte[] event = StreamFrameV6.wrapEvent(payload(10), seed);
            assertTrue((event[0] & 0xFF) >= 0x80);
        }
        assertFalse(StreamFrameV6.isFrameStart('S'));
        assertFalse(StreamFrameV6.isFrameStart(0));
    }

    @Test
    public void seedOfIgnoresReservedBit() {
        byte[] header = {'S', 'T', 'W', 'D', 6, 1, (byte) 0xAA, 0x55};
        assertEquals(0x2A55, StreamFrameV6.seedOf(header));
    }
}
