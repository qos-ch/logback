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
import com.esotericsoftware.kryo.kryo5.Kryo;
import com.esotericsoftware.kryo.kryo5.KryoException;
import com.esotericsoftware.kryo.kryo5.io.Input;
import com.esotericsoftware.kryo.kryo5.io.Output;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Strings which are small once compressed but large once decoded, and bogus lengths.
 */
public class DecodedSizeTest {

    LoggerContext loggerContext = new LoggerContext();
    Logger logger;

    @BeforeEach
    public void setUp() {
        loggerContext.setName("DecodedSizeTest");
        loggerContext.setMDCAdapter(new LogbackMDCAdapter());
        logger = loggerContext.getLogger(DecodedSizeTest.class);
    }

    @Test
    public void messageLongerThanTheEncoderBufferIsDecodedWhole() throws IOException {
        StringBuilder json = new StringBuilder();
        for (int i = 0; json.length() < 80_000; i++) {
            json.append("{\"id\":").append(i).append(",\"status\":\"ACTIVE\"},");
        }
        // 3 bytes per char, hence exactly the most that the decoder accepts
        String longest = "\u4e2d".repeat(EventSizeLimiter.MAX_MESSAGE);
        List<String> messages = List.of("before", longest, json.toString(), "b".repeat(300), "after");

        List<String> decoded = new ArrayList<>();
        // the message in JSON exceeds the limit for version 6
        byte[] bytes = encode(messages, KryoClassicConstants.DEFAULT_MAX_EVENTS_BEFORE_RESET,
                KryoClassicConstants.STREAM_VERSION_5);
        KryoDecoder.DecodeStats stats = KryoDecoderTestUtil.trusted(newDecoder(bytes))
                .decodeWithConsumer(e -> decoded.add(e.getMessage()));
        assertEquals(messages, decoded);
        assertFalse(stats.truncated());
    }

    @Test
    public void tooLongAStringCostsOnlyItsEpoch() throws IOException {
        String tooLong = "a".repeat(KryoClassicConstants.MAX_DECOMPRESSED_STRING_SIZE + 1);
        List<String> decoded = new ArrayList<>();
        KryoDecoder.DecodeStats stats = newDecoder(encode(List.of("1", tooLong, "3", "4", "5"), 3,
                KryoClassicConstants.STREAM_VERSION_6))
                .decodeWithConsumer(e -> decoded.add(e.getMessage()));
        assertEquals(List.of("1", "4", "5"), decoded);
        assertEquals(1, stats.resyncCount());
    }

    /** A length must be checked before memory is allocated for it. */
    @Test
    public void bogusStringLengthIsRejected() {
        for (int length : new int[] { 5, 1 << 30, Integer.MAX_VALUE - 1 }) {
            Output out = new Output(64);
            out.writeVarIntFlag(true, length + 1, true);
            out.writeBytes(new byte[] { 'a', 'b', 'c', 'd' });
            KryoException e = assertThrows(KryoException.class,
                    () -> new KryoDecoder.EventInput(out.toBytes()).readString());
            assertEquals("String of " + length + " characters exceeds the 4 bytes left in the event", e.getMessage());
        }
    }

    @Test
    public void eventInputReadsAllKindsOfStrings() {
        String[] strings = { null, "", "a", "ascii", "\u00e9", "\u4e2d".repeat(1000), "\uD83D\uDE00", "end\u00e9" };
        Output out = new Output(64, -1);
        for (String s : strings) {
            out.writeString(s);
        }
        Input in = new KryoDecoder.EventInput(out.toBytes());
        for (String s : strings) {
            assertEquals(s, in.readString());
        }
        assertEquals(in.limit(), in.position());
    }

    /** Allocating up front would end in an OutOfMemoryError, which the decoder does not handle. */
    @Test
    public void bogusCollectionLengthsRunOutOfInput() {
        Kryo kryo = KryoBuilder.buildLoggerEventKryoVO_CustomV5();
        Output out = new Output(64);
        out.writeVarInt(Integer.MAX_VALUE, true);
        byte[] bytes = out.toBytes();

        assertThrows(KryoException.class,
                () -> new ArgumentArraySerializerV5().read(kryo, new Input(bytes), Object[].class));
        assertThrows(KryoException.class,
                () -> new LoggingEventKryoVOSerializerV5().readCallerData(kryo, new Input(bytes)));
        assertThrows(KryoException.class,
                () -> new MDCPropertyMapSerializerV5(new BasicStringSerializer(16)).readNewEntry(kryo, new Input(bytes)));
        assertThrows(KryoException.class,
                () -> new KeyValuePairCollectionSerializerV5(16).read(kryo, new Input(bytes), kvpListClass()));
        assertThrows(KryoException.class, () -> kryo.readObject(new Input(bytes), ArrayList.class));
        assertThrows(KryoException.class, () -> kryo.readObject(new Input(bytes), HashMap.class));
    }

    /** A valid entry follows, as a HashMap allocates its table only when the first one is added. */
    @Test
    public void bogusLengthOfContextPropertiesIsRejected() {
        Kryo kryo = KryoBuilder.buildLoggerEventKryoVO_CustomV5();
        Output out = new Output(64);
        out.writeVarInt(1 << 30, true);
        kryo.writeClassAndObject(out, "a");
        kryo.writeClassAndObject(out, "b");
        KryoException e = assertThrows(KryoException.class,
                () -> kryo.readObject(new Input(out.toBytes()), HashMap.class));
        assertTrue(e.getMessage().contains("bytes left in the event"), e.getMessage());
    }

    /** Kryo writes a list of nulls as its length and a single byte, so that the input never runs out. */
    @Test
    public void longListOfNullsIsRejected() {
        Kryo kryo = KryoBuilder.buildLoggerEventKryoVO_CustomV5();
        Output out = new Output(64);
        kryo.writeObject(out, new ArrayList<>(Collections.nCopies(10_000_000, null)));
        assertTrue(out.position() < 10);
        KryoException e = assertThrows(KryoException.class,
                () -> kryo.readObject(new Input(out.toBytes()), ArrayList.class));
        assertTrue(e.getMessage().contains("bytes left in the event"), e.getMessage());
    }

    /** Kryo would allocate an Object[] of any length, even within a list that is not sized up front. */
    @Test
    public void typesWhichOnlyReserveAnIdAreRejected() {
        Kryo kryo = KryoBuilder.buildLoggerEventKryoVO_CustomV5();
        // ids are part of the stream format
        assertEquals(10, kryo.getRegistration(Object[].class).getId());
        Output out = new Output(64);
        out.writeVarIntFlag(true, 1 + 1, true); // a list of 1 element
        kryo.writeClass(out, Object[].class);
        out.writeVarInt((1 << 30) + 1, true);
        KryoException e = assertThrows(KryoException.class,
                () -> kryo.readObject(new Input(out.toBytes()), ArrayList.class));
        assertTrue(e.getMessage().contains("Unexpected object of " + Object[].class), e.getMessage());
    }

    @SuppressWarnings("unchecked")
    private static Class<? extends ArrayList<org.slf4j.event.KeyValuePair>> kvpListClass() {
        return (Class<? extends ArrayList<org.slf4j.event.KeyValuePair>>) (Class<?>) ArrayList.class;
    }

    private static KryoDecoder newDecoder(byte[] bytes) throws IOException {
        return new KryoDecoder(new ByteArrayInputStream(bytes));
    }

    private byte[] encode(List<String> messages, int maxEventsBeforeReset, byte streamVersion) throws IOException {
        KryoEncoder encoder = new KryoEncoder();
        encoder.setContext(loggerContext);
        // existing files may contain strings of any size
        encoder.limitSizes = false;
        encoder.allowStreamVersion5ForTesting = true;
        encoder.setStreamVersion(streamVersion);
        encoder.setMaxEventsBeforeReset(maxEventsBeforeReset);
        encoder.start();
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        out.write(encoder.headerBytes());
        for (String message : messages) {
            LoggingEvent event = new LoggingEvent("fqcn", logger, Level.INFO, message, null, null);
            event.setMDCPropertyMap(Map.of());
            out.write(encoder.encode(event));
        }
        out.write(encoder.footerBytes());
        return out.toByteArray();
    }
}
