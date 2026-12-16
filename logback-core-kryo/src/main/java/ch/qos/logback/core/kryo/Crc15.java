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
package ch.qos.logback.core.kryo;

/**
 * CRC-15 with the CAN polynomial {@code x^15+x^14+x^10+x^8+x^7+x^4+x^3+1} ({@code 0x4599}),
 * MSB-first, no xorout. The initial value is given by the caller.
 *
 * <p>Known vector: {@code "123456789"} with init 0 gives {@code 0x059E} (CRC-15/CAN).
 *
 * <p>The polynomial has {@code x+1} as a factor, so every error flipping an odd number
 * of bits is detected, as is every burst of at most 15 bits.
 */
public final class Crc15 {

    public static final int POLY = 0x4599;
    public static final int MASK = 0x7FFF;

    private static final int[] TABLE = new int[256];

    static {
        for (int b = 0; b < 256; b++) {
            int c = b << 7;
            for (int i = 0; i < 8; i++) {
                c = ((c & 0x4000) != 0) ? (c << 1) ^ POLY : c << 1;
            }
            TABLE[b] = c & MASK;
        }
    }

    private int crc;

    public Crc15(int init) {
        this.crc = init & MASK;
    }

    public void update(int b) {
        crc = ((crc << 8) ^ TABLE[((crc >>> 7) ^ b) & 0xFF]) & MASK;
    }

    public void update(byte[] data, int off, int len) {
        int c = crc;
        for (int i = off, end = off + len; i < end; i++) {
            c = ((c << 8) ^ TABLE[((c >>> 7) ^ data[i]) & 0xFF]) & MASK;
        }
        crc = c;
    }

    public int getValue() {
        return crc;
    }
}
