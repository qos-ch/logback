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

import ch.qos.logback.classic.Level;
import ch.qos.logback.classic.Logger;
import ch.qos.logback.classic.LoggerContext;
import ch.qos.logback.classic.spi.LoggingEvent;
import ch.qos.logback.classic.util.LogbackMDCAdapter;
import ch.qos.logback.core.testUtil.RandomUtil;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;

import static ch.qos.logback.classic.kryo.KryoClassicConstants.STREAM_VERSION_5;
import static ch.qos.logback.classic.kryo.KryoClassicConstants.STREAM_VERSION_6;
import static ch.qos.logback.core.kryo.KryoCoreConstants.KRYO_UNSAFE_PROPERTY_KEY;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Stream version 6: 8-byte header with a CRC seed, frames with a marker bit and a 15-bit CRC.
 */
public class StreamV6Test {

    LoggerContext loggerContext = new LoggerContext();
    int diff = RandomUtil.getPositiveInt();
    LogbackMDCAdapter logbackMDCAdapter = new LogbackMDCAdapter();
    Logger logger;

    @BeforeAll
    public static void beforeAll() {
        System.setProperty(KRYO_UNSAFE_PROPERTY_KEY, "false");
    }

    @AfterAll
    public static void afterAll() {
        System.clearProperty(KRYO_UNSAFE_PROPERTY_KEY);
    }

    @BeforeEach
    public void setUp() {
        loggerContext.setName("StreamV6Test");
        loggerContext.setMDCAdapter(logbackMDCAdapter);
        logger = loggerContext.getLogger(StreamV6Test.class);
    }

    @Test
    public void headerCarriesSeed() {
        KryoEncoder encoder = newEncoder(STREAM_VERSION_6, 0xFFFF_ABCD);
        byte[] header = encoder.headerBytes();
        assertEquals(StreamFrameV6.HEADER_SIZE, header.length);
        assertEquals(STREAM_VERSION_6, header[4]);
        assertEquals(0, header[6] & 0x80, "reserved bit");
        assertEquals(0x2BCD, StreamFrameV6.seedOf(header));
        assertEquals(0x2BCD, encoder.crcSeed);
    }

    /** Several epochs and a footer; each epoch can be decoded on its own from its offset. */
    @Test
    public void roundTripWithEpochResets() throws IOException {
        KryoEncoder encoder = newEncoder(STREAM_VERSION_6, null);
        encoder.setMaxEventsBeforeReset(3);
        List<LoggingEventKryoVO> expected = new ArrayList<>();
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        out.write(encoder.headerBytes());
        appendEvents(encoder, 0, 10, expected, out);
        out.write(encoder.footerBytes());
        byte[] bytes = out.toByteArray();

        File file = write(bytes, "v6-epochs.kryo");
        KryoDecoder decoder = new KryoDecoder(file);
        assertEquals(STREAM_VERSION_6, decoder.getStreamVersion());
        List<Long> offsets = new ArrayList<>();
        List<LoggingEventKryoVO> actual = new ArrayList<>();
        decoder.setEpochListener((offset, firstOrdinal) -> offsets.add(offset));
        KryoDecoder.DecodeStats stats = decoder.decodeWithConsumer(actual::add);

        assertEquals(expected, actual);
        assertEquals(0, stats.resyncCount());
        assertFalse(stats.truncated());
        assertEquals(bytes.length, stats.bytesConsumed());
        assertEquals(4, offsets.size(), "first header plus resets after events 3, 6 and 9");

        List<LoggingEventKryoVO> tail = new KryoDecoder(file, offsets.get(2)).decodeAsList();
        assertEquals(expected.subList(6, 10), tail);
    }

    /** A logged STWD is part of a valid payload, not a torn write. */
    @Test
    public void magicInsideLoggedString() throws IOException {
        for (String value : new String[]{"STWD51", "x STWD ok", "STWD\u0006\u0001ab", "STWD"}) {
            KryoEncoder encoder = newEncoder(STREAM_VERSION_6, null);
            List<LoggingEventKryoVO> expected = new ArrayList<>();
            ByteArrayOutputStream out = new ByteArrayOutputStream();
            out.write(encoder.headerBytes());
            appendEvents(encoder, 0, 2, expected, out);
            LoggingEvent event = new LoggingEvent("x", logger, Level.INFO, "user {}", null, new Object[]{value});
            expected.add(new LoggingEventKryoVO(event));
            out.write(encoder.encode(event));
            appendEvents(encoder, 3, 3, expected, out);

            List<LoggingEventKryoVO> actual = new ArrayList<>();
            KryoDecoder.DecodeStats stats = new KryoDecoder(write(out.toByteArray(), "v6-magic.kryo"))
                    .decodeWithConsumer(actual::add);
            assertEquals(expected, actual, value);
            assertEquals(0, stats.resyncCount(), value);
        }
    }

    /** A torn EVENT followed by an appended session: decoding resumes at the new header. */
    @Test
    public void tornEventThenAppendedSession() throws IOException {
        KryoEncoder first = newEncoder(STREAM_VERSION_6, null);
        KryoEncoder second = newEncoder(STREAM_VERSION_6, null);
        List<LoggingEventKryoVO> expected = new ArrayList<>();
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        out.write(first.headerBytes());
        appendEvents(first, 0, 3, expected, out);
        LoggingEvent torn = new LoggingEvent("x", logger, Level.INFO,
                "torn-payload-".repeat(20) + "{}", null, new Object[]{99});
        byte[] framed = first.encode(torn);
        out.write(framed, 0, 3 + 10);
        out.write(second.headerBytes());
        appendEvents(second, 3, 4, expected, out);

        List<LoggingEventKryoVO> actual = new ArrayList<>();
        KryoDecoder.DecodeStats stats = new KryoDecoder(write(out.toByteArray(), "v6-torn.kryo"))
                .decodeWithConsumer(actual::add);
        assertEquals(expected, actual);
        assertTrue(stats.resyncCount() > 0);
    }

    /** Zero-filled bytes, as left by some filesystems after a crash, fail the marker bit. */
    @Test
    public void zeroFilledRegion() throws IOException {
        KryoEncoder first = newEncoder(STREAM_VERSION_6, null);
        KryoEncoder second = newEncoder(STREAM_VERSION_6, null);
        List<LoggingEventKryoVO> expected = new ArrayList<>();
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        out.write(first.headerBytes());
        appendEvents(first, 0, 3, expected, out);
        out.write(new byte[64]);
        out.write(second.headerBytes());
        appendEvents(second, 3, 2, expected, out);

        List<LoggingEventKryoVO> actual = new ArrayList<>();
        KryoDecoder.DecodeStats stats = new KryoDecoder(write(out.toByteArray(), "v6-zeros.kryo"))
                .decodeWithConsumer(actual::add);
        assertEquals(expected, actual);
        assertTrue(stats.resyncCount() > 0);
    }

    /**
     * Frames of an epoch whose header was lost (as when a torn frame swallows it) are checked
     * against the previous epoch's seed. They fail the CRC instead of being decoded with the
     * wrong state, and decoding resumes at the next header.
     */
    @Test
    public void framesWithoutTheirHeaderAreRejected() throws IOException {
        KryoEncoder a = newEncoder(STREAM_VERSION_6, 0x1111);
        KryoEncoder b = newEncoder(STREAM_VERSION_6, 0x2222);
        KryoEncoder c = newEncoder(STREAM_VERSION_6, 0x3333);
        List<LoggingEventKryoVO> expected = new ArrayList<>();
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        out.write(a.headerBytes());
        appendEvents(a, 0, 3, expected, out);
        b.headerBytes(); // sets b's seed; the header itself is lost
        appendEvents(b, 3, 3, new ArrayList<>(), out);
        out.write(c.headerBytes());
        appendEvents(c, 6, 2, expected, out);

        List<LoggingEventKryoVO> actual = new ArrayList<>();
        KryoDecoder.DecodeStats stats = new KryoDecoder(write(out.toByteArray(), "v6-lost-header.kryo"))
                .decodeWithConsumer(actual::add);
        assertEquals(expected, actual);
        assertTrue(stats.resyncCount() > 0);
    }

    /** A file may switch versions between sessions, e.g. after an upgrade. */
    @Test
    public void mixedVersionSessions() throws IOException {
        KryoEncoder v5 = newEncoder(STREAM_VERSION_5, null);
        KryoEncoder v6 = newEncoder(STREAM_VERSION_6, null);
        KryoEncoder v5again = newEncoder(STREAM_VERSION_5, null);
        List<LoggingEventKryoVO> expected = new ArrayList<>();
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        out.write(v5.headerBytes());
        appendEvents(v5, 0, 3, expected, out);
        out.write(v5.footerBytes());
        out.write(v6.headerBytes());
        appendEvents(v6, 3, 3, expected, out);
        out.write(v6.footerBytes());
        out.write(v5again.headerBytes());
        appendEvents(v5again, 6, 2, expected, out);
        byte[] bytes = out.toByteArray();

        List<LoggingEventKryoVO> actual = new ArrayList<>();
        KryoDecoder.DecodeStats stats = KryoDecoderTestUtil.acceptV5(new KryoDecoder(write(bytes, "v5-v6-v5.kryo")))
                .decodeWithConsumer(actual::add);
        assertEquals(expected, actual);
        assertEquals(0, stats.resyncCount());
        assertEquals(bytes.length, stats.bytesConsumed());
    }

    /** The events before the switch to version 5 are decoded, its header is not reported. */
    @Test
    public void laterV5SessionIsRefusedByDefault() throws IOException {
        KryoEncoder v6 = newEncoder(STREAM_VERSION_6, null);
        KryoEncoder v5 = newEncoder(STREAM_VERSION_5, null);
        List<LoggingEventKryoVO> expected = new ArrayList<>();
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        out.write(v6.headerBytes());
        appendEvents(v6, 0, 3, expected, out);
        out.write(v6.footerBytes());
        int v6Length = out.size();
        out.write(v5.headerBytes());
        appendEvents(v5, 3, 3, new ArrayList<>(), out);

        List<LoggingEventKryoVO> actual = new ArrayList<>();
        List<Long> offsets = new ArrayList<>();
        KryoDecoder decoder = new KryoDecoder(write(out.toByteArray(), "v6-v5.kryo"));
        decoder.setEpochListener((offset, firstOrdinal) -> offsets.add(offset));
        KryoDecoder.DecodeStats stats = decoder.decodeWithConsumer(actual::add);
        assertEquals(expected, actual);
        assertTrue(stats.truncated());
        assertEquals(v6Length, stats.bytesConsumed());
        assertEquals(List.of(0L), offsets);
    }

    /** A file cut inside its last event is reported as truncated. */
    @Test
    public void fileEndingMidEvent() throws IOException {
        KryoEncoder encoder = newEncoder(STREAM_VERSION_6, null);
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        out.write(encoder.headerBytes());
        appendEvents(encoder, 0, 5, new ArrayList<>(), out);
        int fiveEvents = out.size();
        appendEvents(encoder, 5, 1, new ArrayList<>(), out);
        byte[] clean = out.toByteArray();
        byte[] bytes = java.util.Arrays.copyOf(clean, fiveEvents + (clean.length - fiveEvents) / 2);

        KryoDecoder.DecodeStats stats = new KryoDecoder(write(bytes, "v6-cut.kryo")).decodeWithConsumer(e -> {
        });
        assertEquals(5, stats.count());
        assertTrue(stats.endedMidEvent());
        assertEquals(fiveEvents, stats.bytesConsumed());
    }

    private File write(byte[] bytes, String name) throws IOException {
        Path path = Path.of(KryoClassicTestConstants.TEST_OUTPUT_DIR_PREFIX + diff + "/" + name);
        Files.createDirectories(path.getParent());
        Files.write(path, bytes);
        return path.toFile();
    }

    private KryoEncoder newEncoder(byte streamVersion, Integer fixedSeed) {
        KryoEncoder encoder = new KryoEncoder();
        encoder.setContext(loggerContext);
        encoder.setSerializerType(KryoEncoder.SerializerType.Custom);
        encoder.setStreamVersion(streamVersion);
        encoder.allowStreamVersion5ForTesting = true; // V5 fixtures for the decoder
        if (fixedSeed != null) {
            encoder.crcSeedSource = () -> fixedSeed;
        }
        encoder.start();
        return encoder;
    }

    private void appendEvents(KryoEncoder encoder, int startIndex, int count,
                              List<LoggingEventKryoVO> expected, ByteArrayOutputStream out) throws IOException {
        for (int i = 0; i < count; i++) {
            LoggingEvent event = new LoggingEvent("x", logger, Level.INFO,
                    "v6 {}", null, new Object[]{startIndex + i});
            expected.add(new LoggingEventKryoVO(event));
            out.write(encoder.encode(event));
        }
    }
}
