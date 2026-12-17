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

import ch.qos.logback.classic.LoggerContext;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.MethodSource;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.stream.Stream;

import static ch.qos.logback.core.kryo.KryoCoreConstants.KRYO_UNSAFE_PROPERTY_KEY;
import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Guards the wire format: {@link GoldenEvents} encoded by {@link KryoEncoder} must give the
 * golden streams byte for byte, and the golden streams must decode to those events.
 *
 * <p>To rewrite the golden streams after a deliberate format change, run this test with
 * {@code -Dlogback.kryo.golden.write=true}.
 */
public class GoldenStreamTest {

    @BeforeAll
    public static void beforeAll() {
        System.setProperty(KRYO_UNSAFE_PROPERTY_KEY, "false");
    }

    @AfterAll
    public static void afterAll() {
        System.clearProperty(KRYO_UNSAFE_PROPERTY_KEY);
    }

    static Stream<EncoderVersionTag> tags() {
        return Stream.of(EncoderVersionTag.VANILLA, EncoderVersionTag.CUSTOM_V5, EncoderVersionTag.CUSTOM_V6);
    }

    /**
     * Seeds handed out, in order, to the headers of the V6 golden stream. The second has its
     * reserved top bit set, which the encoder must clear.
     */
    static final int[] V6_SEEDS = {0x1234, 0xF0F0, 0x0001};

    /** Epoch length of the V6 golden stream, short enough for it to contain epoch resets. */
    static final int V6_MAX_EVENTS_BEFORE_RESET = 6;

    static byte[] encode(EncoderVersionTag tag) throws IOException {
        KryoEncoder encoder = new KryoEncoder();
        encoder.setContext(new LoggerContext());
        encoder.setSerializerType(tag.serializerType());
        encoder.setStreamVersion(tag.streamVersion());
        encoder.allowStreamVersion5ForTesting = true; // the V5 golden stream is still checked
        if (tag == EncoderVersionTag.CUSTOM_V6) {
            // the seed is random in production; fix it so that the stream is reproducible
            int[] next = {0};
            encoder.crcSeedSource = () -> V6_SEEDS[next[0]++];
            encoder.setMaxEventsBeforeReset(V6_MAX_EVENTS_BEFORE_RESET);
        }
        encoder.start();

        ByteArrayOutputStream out = new ByteArrayOutputStream();
        out.write(encoder.headerBytes());
        for (LoggingEventKryoVO event : GoldenEvents.events()) {
            out.write(encoder.encode(event));
        }
        out.write(encoder.footerBytes());
        return out.toByteArray();
    }

    @ParameterizedTest(name = "{0}")
    @MethodSource("tags")
    public void encoderReproducesGoldenStream(EncoderVersionTag tag) throws IOException {
        byte[] actual = encode(tag);
        if (Boolean.getBoolean(GoldenEvents.WRITE_PROPERTY)) {
            Path target = Path.of(GoldenEvents.SOURCE_FOLDER, GoldenEvents.fileName(tag));
            Files.createDirectories(target.getParent());
            Files.write(target, actual);
            System.out.println("Wrote golden stream " + target.toAbsolutePath() + " (" + actual.length + " bytes)");
            return;
        }
        assertArrayEquals(GoldenEvents.readGolden(tag), actual, "wire format of " + tag + " changed");
    }

    @ParameterizedTest(name = "{0}")
    @MethodSource("tags")
    public void goldenStreamDecodes(EncoderVersionTag tag) throws IOException {
        Path dir = Path.of(KryoClassicTestConstants.TEST_OUTPUT_DIR_PREFIX, "golden");
        Files.createDirectories(dir);
        File file = dir.resolve(GoldenEvents.fileName(tag)).toFile();
        Files.write(file.toPath(), GoldenEvents.readGolden(tag));

        KryoDecoder decoder = KryoDecoderTestUtil.trusted(new KryoDecoder(file));
        assertEquals(tag.serializerType(), decoder.getSerializerType());
        assertEquals(tag.streamVersion(), decoder.getStreamVersion());
        List<LoggingEventKryoVO> decoded = decoder.decodeAsList();
        assertEquals(GoldenEvents.events(), decoded);
    }

    /** Only version 6 with logback's own serializers is decoded without trusting the source. */
    @ParameterizedTest(name = "{0}")
    @MethodSource("tags")
    public void otherFormatsAreRefusedByDefault(EncoderVersionTag tag) throws IOException {
        KryoDecoder decoder = new KryoDecoder(new ByteArrayInputStream(GoldenEvents.readGolden(tag)));
        assertFalse(decoder.isTrustedSource());
        if (tag == EncoderVersionTag.CUSTOM_V6) {
            assertEquals(GoldenEvents.events(), decoder.decodeAsList());
        } else {
            assertRefused(decoder);
        }
    }

    /** The encoder does not write this combination, but a crafted header may announce it. */
    @Test
    public void vanillaSerializersInVersion6AreRefusedByDefault() throws IOException {
        byte[] crafted = GoldenEvents.readGolden(EncoderVersionTag.CUSTOM_V6);
        crafted[5] = 0; // flags
        KryoDecoder decoder = new KryoDecoder(new ByteArrayInputStream(crafted));
        assertEquals(KryoClassicConstants.STREAM_VERSION_6, decoder.getStreamVersion());
        assertEquals(KryoEncoder.SerializerType.Vanilla, decoder.getSerializerType());
        assertRefused(decoder);
    }

    /** Switching to the Vanilla serializers later on does not get around the check. */
    @Test
    public void laterSwitchToVanillaIsRefusedByDefault() throws IOException {
        byte[] golden = GoldenEvents.readGolden(EncoderVersionTag.CUSTOM_V6);
        byte[] crafted = golden.clone();
        crafted[5] = 0; // flags
        for (byte[] second : new byte[][] { crafted, GoldenEvents.readGolden(EncoderVersionTag.VANILLA) }) {
            ByteArrayOutputStream out = new ByteArrayOutputStream();
            out.write(golden);
            out.write(second);
            List<LoggingEventKryoVO> decoded = new ArrayList<>();
            KryoDecoder.DecodeStats stats = new KryoDecoder(new ByteArrayInputStream(out.toByteArray()))
                    .decodeWithConsumer(decoded::add);
            assertEquals(GoldenEvents.events(), decoded);
            assertTrue(stats.truncated());
            assertEquals(golden.length, stats.bytesConsumed());
        }
    }

    private static void assertRefused(KryoDecoder decoder) {
        IOException e = assertThrows(IOException.class, decoder::decodeAsList);
        assertTrue(e.getMessage().contains("setTrustedSource(true)"), e.getMessage());
    }

    /** The V6 golden stream has one epoch per seed, each header carrying its seed. */
    @Test
    public void v6GoldenStreamEpochsAndSeeds() throws IOException {
        byte[] golden = GoldenEvents.readGolden(EncoderVersionTag.CUSTOM_V6);
        Path file = Path.of(KryoClassicTestConstants.TEST_OUTPUT_DIR_PREFIX, "golden",
                "epochs" + EncoderVersionTag.CUSTOM_V6.toSuffix());
        Files.createDirectories(file.getParent());
        Files.write(file, golden);

        List<Long> offsets = new ArrayList<>();
        KryoDecoder decoder = new KryoDecoder(file.toFile());
        decoder.setEpochListener((offset, firstOrdinal) -> offsets.add(offset));
        KryoDecoder.DecodeStats stats = decoder.decodeWithConsumer(event -> {
        });

        assertEquals(0, stats.resyncCount());
        assertEquals(golden.length, stats.bytesConsumed());
        assertEquals(V6_SEEDS.length, offsets.size(), "epochs");
        for (int i = 0; i < offsets.size(); i++) {
            int at = offsets.get(i).intValue();
            byte[] header = Arrays.copyOfRange(golden, at, at + StreamFrameV6.HEADER_SIZE);
            assertEquals(V6_SEEDS[i] & StreamFrameV6.SEED_MASK, StreamFrameV6.seedOf(header), "seed of epoch " + i);
            assertEquals(0, header[6] & 0x80, "reserved bit of epoch " + i);
        }
    }
}
