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

import org.junit.jupiter.api.Test;

import java.nio.charset.StandardCharsets;
import java.util.Random;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotEquals;

public class Crc15Test {

    @Test
    public void canCheckValue() {
        byte[] data = "123456789".getBytes(StandardCharsets.US_ASCII);
        Crc15 crc = new Crc15(0);
        crc.update(data, 0, data.length);
        assertEquals(0x059E, crc.getValue());
    }

    @Test
    public void tableMatchesBitwise() {
        Random random = new Random(42);
        for (int n = 0; n < 1000; n++) {
            byte[] data = new byte[random.nextInt(40)];
            random.nextBytes(data);
            int init = random.nextInt() & Crc15.MASK;
            Crc15 crc = new Crc15(init);
            crc.update(data, 0, data.length);
            assertEquals(bitwise(init, data), crc.getValue());
        }
    }

    @Test
    public void singleByteUpdateMatchesArrayUpdate() {
        byte[] data = "logback".getBytes(StandardCharsets.US_ASCII);
        Crc15 a = new Crc15(0x1234);
        a.update(data, 0, data.length);
        Crc15 b = new Crc15(0x1234);
        for (byte d : data) {
            b.update(d);
        }
        assertEquals(a.getValue(), b.getValue());
    }

    /** Distinct initial values give distinct CRCs for the same data. */
    @Test
    public void initChangesResult() {
        byte[] data = "logback".getBytes(StandardCharsets.US_ASCII);
        Crc15 reference = new Crc15(0);
        reference.update(data, 0, data.length);
        for (int init = 1; init <= Crc15.MASK; init++) {
            Crc15 crc = new Crc15(init);
            crc.update(data, 0, data.length);
            assertNotEquals(reference.getValue(), crc.getValue(), "init " + init);
        }
    }

    private static int bitwise(int init, byte[] data) {
        int c = init;
        for (byte d : data) {
            for (int i = 7; i >= 0; i--) {
                int top = (c >>> 14) & 1;
                c = (c << 1) & Crc15.MASK;
                if ((top ^ ((d >>> i) & 1)) != 0) {
                    c ^= Crc15.POLY;
                }
            }
        }
        return c;
    }
}
