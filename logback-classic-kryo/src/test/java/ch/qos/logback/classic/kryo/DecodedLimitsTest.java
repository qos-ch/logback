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
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.slf4j.event.KeyValuePair;
import org.slf4j.helpers.BasicMarkerFactory;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Random;
import java.util.function.BiConsumer;

import static ch.qos.logback.classic.kryo.EventSizeLimiter.*;
import static ch.qos.logback.classic.kryo.KryoClassicConstants.MAX_NESTED_THROWABLES;
import static ch.qos.logback.classic.kryo.KryoClassicConstants.STREAM_VERSION_5;
import static ch.qos.logback.classic.kryo.KryoClassicConstants.STREAM_VERSION_6;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * {@link KryoDecoder} drops the version 6 events which exceed the limits of {@link KryoEncoder}.
 */
public class DecodedLimitsTest {

    LoggerContext loggerContext = new LoggerContext();
    Logger logger;

    @BeforeEach
    public void setUp() {
        loggerContext.setName("DecodedLimitsTest");
        loggerContext.setMDCAdapter(new LogbackMDCAdapter());
        logger = loggerContext.getLogger("a.b.C");
    }

    /** Each limit, with a way to make an event of the given size. */
    enum Limit {
        MESSAGE(MAX_MESSAGE, (e, n) -> e.setMessage("m".repeat(n))),
        THREAD_NAME(MAX_THREAD_NAME, (e, n) -> e.setThreadName("t".repeat(n))),
        LOGGER_NAME(MAX_LOGGER_NAME, (e, n) -> e.setLoggerName("l".repeat(n))),
        ARGUMENTS(MAX_ARGUMENTS, (e, n) -> e.setArgumentArray(filled(n, "a"))),
        // the same string twice: the second one is taken from the decoder's cache
        ARGUMENTS_TOTAL(MAX_ARGUMENTS_TOTAL, (e, n) -> e.setArgumentArray(
                new Object[] { "a".repeat(MAX_ARGUMENTS_TOTAL / 2), "a".repeat(MAX_ARGUMENTS_TOTAL / 2),
                        "a".repeat(n - MAX_ARGUMENTS_TOTAL) })),
        KVP(MAX_KEY_VALUE_PAIRS, (e, n) -> {
            for (int i = 0; i < n; i++)
                e.addKeyValuePair(new KeyValuePair("k" + i, i));
        }),
        KVP_KEY(MAX_KVP_KEY, (e, n) -> e.addKeyValuePair(new KeyValuePair("k".repeat(n), 1))),
        KVP_VALUES_TOTAL(MAX_KVP_VALUES_TOTAL, (e, n) -> e.addKeyValuePair(new KeyValuePair("k", "v".repeat(n)))),
        MDC(MAX_MDC_ENTRIES, (e, n) -> {
            Map<String, String> map = new HashMap<>();
            for (int i = 0; i < n; i++)
                map.put("k" + i, "v");
            e.setMDCPropertyMap(map);
        }),
        MDC_KEY(MAX_MDC_KEY, (e, n) -> e.setMDCPropertyMap(Map.of("k".repeat(n), "v"))),
        MDC_VALUES_TOTAL(MAX_MDC_VALUES_TOTAL, (e, n) -> e.setMDCPropertyMap(Map.of("k", "v".repeat(n)))),
        MARKERS(MAX_MARKERS, (e, n) -> {
            for (int i = 0; i < n; i++)
                e.addMarker(new BasicMarkerFactory().getDetachedMarker("M" + i));
        }),
        MARKER_NAME(MAX_MARKER_NAME,
                (e, n) -> e.addMarker(new BasicMarkerFactory().getDetachedMarker("M".repeat(n)))),
        CALLER_DATA(MAX_CALLER_DATA, (e, n) -> e.setCallerData(frames(n))),
        THROWABLE_MESSAGE(MAX_THROWABLE_MESSAGE, (e, n) -> setThrowable(e, new Exception("m".repeat(n)))),
        STACK_FRAMES(MAX_STACK_FRAMES, (e, n) -> {
            Exception t = new Exception("m");
            t.setStackTrace(frames(n));
            setThrowable(e, t);
        }),
        SUPPRESSED(MAX_SUPPRESSED, (e, n) -> {
            Exception t = new Exception("m");
            for (int i = 0; i < n; i++)
                t.addSuppressed(new Exception("s" + i));
            setThrowable(e, t);
        }),
        THROWABLE_DEPTH(MAX_THROWABLE_DEPTH, (e, n) -> setThrowable(e, chain(n, 1))),
        // 5 causes deep, then up to 2 suppressed exceptions for the first ones of the chain
        THROWABLES(MAX_THROWABLES, (e, n) -> {
            Throwable t = chain(5, 1);
            int count = 5;
            for (Throwable p = t; count < n; p = p.getCause())
                for (int i = 0; i < MAX_SUPPRESSED && count < n; i++, count++)
                    p.addSuppressed(new Exception("s" + count));
            setThrowable(e, t);
        });

        final int max;
        final BiConsumer<LoggingEvent, Integer> setter;

        Limit(int max, BiConsumer<LoggingEvent, Integer> setter) {
            this.max = max;
            this.setter = setter;
        }
    }

    @ParameterizedTest
    @EnumSource(Limit.class)
    public void atTheLimit(Limit limit) throws Exception {
        LoggingEvent event = event(limit, limit.max);
        List<LoggingEventKryoVO> decoded = new ArrayList<>();
        KryoDecoder.DecodeStats stats = decode(encode(STREAM_VERSION_6, false, 100, event("1"), event, event("3")),
                decoded);
        assertEquals(List.of(new LoggingEventKryoVO(event)), decoded.subList(1, decoded.size() - 1));
        assertFalse(stats.truncated());
    }

    /** Only the event itself is lost, not those after it in the same epoch. */
    @ParameterizedTest
    @EnumSource(Limit.class)
    public void beyondTheLimit(Limit limit) throws Exception {
        LoggingEvent event = event(limit, limit.max + 1);
        List<LoggingEventKryoVO> decoded = new ArrayList<>();
        KryoDecoder.DecodeStats stats = decode(encode(STREAM_VERSION_6, false, 100, event("1"), event, event("3")),
                decoded);
        assertEquals(List.of("1", "3"), messages(decoded));
        assertEquals(2, stats.count());
        assertEquals(1, stats.resyncCount());
        assertTrue(stats.truncated());
    }

    /** Encoders which write version 5 have no limits. */
    @ParameterizedTest
    @EnumSource(Limit.class)
    public void beyondTheLimitInVersion5(Limit limit) throws Exception {
        LoggingEvent event = event(limit, limit.max + 1);
        List<LoggingEventKryoVO> decoded = new ArrayList<>();
        KryoDecoder.DecodeStats stats = decode(encode(STREAM_VERSION_5, false, 100, event), decoded);
        assertEquals(List.of(new LoggingEventKryoVO(event)), decoded);
        assertFalse(stats.truncated());
    }

    @Test
    public void nestedThrowablesInVersion5() throws Exception {
        LoggingEvent event = event("x");
        setThrowable(event, chain(MAX_NESTED_THROWABLES, 3));
        List<LoggingEventKryoVO> decoded = new ArrayList<>();
        decode(encode(STREAM_VERSION_5, false, 100, event), decoded);
        assertEquals(List.of(new LoggingEventKryoVO(event)), decoded);
    }

    /** As decoding the event fails midway, the rest of its epoch is lost. */
    @ParameterizedTest
    @ValueSource(bytes = { STREAM_VERSION_5, STREAM_VERSION_6 })
    public void thousandsOfNestedCausesDoNotOverflowTheStack(byte streamVersion) throws Exception {
        byte[][] bytes = new byte[1][];
        Throwable[] failure = new Throwable[1];
        // building and encoding such an event takes a large stack as well
        Thread thread = new Thread(null, () -> {
            try {
                LoggingEvent event = event("2");
                setThrowable(event, chain(5000, 0));
                bytes[0] = encode(streamVersion, false, 3, event("1"), event, event("3"), event("4"));
            } catch (Throwable t) {
                failure[0] = t;
            }
        }, "large-stack", 512L * 1024 * 1024);
        thread.start();
        thread.join();
        assertNull(failure[0]);

        List<LoggingEventKryoVO> decoded = new ArrayList<>();
        KryoDecoder.DecodeStats stats = decode(bytes[0], decoded);
        assertEquals(List.of("1", "4"), messages(decoded));
        assertEquals(1, stats.resyncCount());
    }

    @Test
    @SuppressWarnings({ "unchecked", "rawtypes" })
    public void markerListWithAnotherObject() throws Exception {
        LoggingEvent event = event("2");
        event.addMarker(new BasicMarkerFactory().getDetachedMarker("M"));
        ((List) event.getMarkerList()).add("not a marker");
        List<LoggingEventKryoVO> decoded = new ArrayList<>();
        KryoDecoder.DecodeStats stats = decode(encode(STREAM_VERSION_6, false, 100, event("1"), event, event("3")),
                decoded);
        assertEquals(List.of("1", "3"), messages(decoded));
        assertEquals(1, stats.resyncCount());
    }

    /** Guards against a decoder stricter than the encoder: whatever the event, once limited it is accepted. */
    @Test
    public void eventsLimitedByTheEncoderAreAccepted() throws Exception {
        for (int seed = 0; seed < 50; seed++) {
            Random random = new Random(seed);
            LoggingEvent[] events = new LoggingEvent[20];
            Arrays.setAll(events, i -> randomEvent(random));
            List<LoggingEventKryoVO> decoded = new ArrayList<>();
            KryoDecoder.DecodeStats stats = decode(encode(STREAM_VERSION_6, true, 7, events), decoded);
            assertEquals(events.length, decoded.size(), "seed " + seed);
            assertEquals(0, stats.resyncCount(), "seed " + seed);
        }
    }

    private LoggingEvent randomEvent(Random r) {
        LoggingEvent event = event(randomString(r, MAX_MESSAGE));
        event.setThreadName(randomString(r, MAX_THREAD_NAME));
        if (r.nextBoolean()) {
            Object[] arguments = new Object[r.nextInt(2 * MAX_ARGUMENTS)];
            for (int i = 0; i < arguments.length; i++) {
                int kind = r.nextInt(4);
                String s = randomString(r, 3000);
                arguments[i] = kind == 0 ? null : kind == 1 ? (Object) i : kind == 2 ? new StringBuilder(s) : s;
            }
            event.setArgumentArray(arguments);
        }
        Map<String, String> mdc = new HashMap<>();
        for (int i = r.nextInt(2 * MAX_MDC_ENTRIES); i > 0; i--)
            mdc.put(randomString(r, MAX_MDC_KEY) + i, randomString(r, 400));
        event.setMDCPropertyMap(mdc);
        if (r.nextInt(3) == 0) {
            for (int i = r.nextInt(2 * MAX_KEY_VALUE_PAIRS); i > 0; i--)
                event.addKeyValuePair(new KeyValuePair(randomString(r, MAX_KVP_KEY), randomString(r, 3000)));
            for (int i = r.nextInt(2 * MAX_MARKERS); i > 0; i--)
                event.addMarker(new BasicMarkerFactory().getDetachedMarker("M" + randomString(r, MAX_MARKER_NAME)));
            event.setCallerData(frames(r.nextInt(2 * MAX_CALLER_DATA)));
            setThrowable(event, randomThrowable(r, 1));
        }
        return event;
    }

    private static Throwable randomThrowable(Random r, int depth) {
        boolean hasCause = depth < 2 * MAX_THROWABLE_DEPTH && r.nextInt(5) > 0;
        Throwable t = new Exception(randomString(r, MAX_THROWABLE_MESSAGE),
                hasCause ? randomThrowable(r, depth + 1) : null);
        t.setStackTrace(frames(r.nextInt(20) == 0 ? MAX_STACK_FRAMES + 100 : r.nextInt(5)));
        if (depth < 4) {
            for (int i = r.nextInt(2 * MAX_SUPPRESSED); i > 0; i--)
                t.addSuppressed(randomThrowable(r, depth + 3));
        }
        return t;
    }

    /** Often short, at times up to twice {@code max} chars, possibly with unpaired surrogates. */
    private static String randomString(Random r, int max) {
        char[] alphabet = r.nextBoolean() ? new char[] { 'a', 'b' }
                : new char[] { 'a', '\u00e9', '\u4e2d', '\ud83d', '\ude00' };
        char[] chars = new char[r.nextInt(5) == 0 ? r.nextInt(2 * max) : r.nextInt(40)];
        Arrays.fill(chars, alphabet[r.nextInt(alphabet.length)]);
        for (int i = 0; i < Math.min(20, chars.length); i++)
            chars[r.nextInt(chars.length)] = alphabet[r.nextInt(alphabet.length)];
        return new String(chars);
    }

    private static Object[] filled(int n, Object value) {
        Object[] array = new Object[n];
        Arrays.fill(array, value);
        return array;
    }

    private static StackTraceElement[] frames(int n) {
        StackTraceElement[] frames = new StackTraceElement[n];
        Arrays.setAll(frames, i -> new StackTraceElement("C" + i % 7, "m", "C.java", i));
        return frames;
    }

    private static Throwable chain(int n, int frames) {
        Throwable t = null;
        for (int i = 0; i < n; i++) {
            t = new Exception("m", t);
            t.setStackTrace(frames(frames));
        }
        return t;
    }

    private static void setThrowable(LoggingEvent event, Throwable throwable) {
        event.setThrowableProxy(new ch.qos.logback.classic.spi.ThrowableProxy(throwable));
    }

    private LoggingEvent event(String message) {
        return new LoggingEvent("fqcn", logger, Level.INFO, message, null, null);
    }

    private LoggingEvent event(Limit limit, int size) {
        // neither the message nor the MDC can be set twice
        LoggingEvent event = event(null);
        limit.setter.accept(event, size);
        return event;
    }

    private static List<String> messages(List<LoggingEventKryoVO> events) {
        List<String> messages = new ArrayList<>();
        events.forEach(e -> messages.add(e.getMessage()));
        return messages;
    }

    private static KryoDecoder.DecodeStats decode(byte[] bytes, List<LoggingEventKryoVO> decoded) throws IOException {
        return KryoDecoderTestUtil.trusted(new KryoDecoder(new ByteArrayInputStream(bytes)))
                .decodeWithConsumer(decoded::add);
    }

    private byte[] encode(byte streamVersion, boolean limitSizes, int maxEventsBeforeReset, LoggingEvent... events)
            throws IOException {
        KryoEncoder encoder = new KryoEncoder();
        encoder.setContext(loggerContext);
        encoder.allowStreamVersion5ForTesting = true;
        encoder.setStreamVersion(streamVersion);
        encoder.limitSizes = limitSizes;
        encoder.setMaxEventsBeforeReset(maxEventsBeforeReset);
        encoder.start();
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        out.write(encoder.headerBytes());
        for (LoggingEvent event : events) {
            out.write(encoder.encode(event));
        }
        out.write(encoder.footerBytes());
        return out.toByteArray();
    }
}
