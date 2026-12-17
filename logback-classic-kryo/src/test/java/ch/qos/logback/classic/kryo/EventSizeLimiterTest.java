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
import ch.qos.logback.classic.spi.IThrowableProxy;
import ch.qos.logback.classic.spi.LoggingEvent;
import ch.qos.logback.classic.util.LogbackMDCAdapter;
import ch.qos.logback.core.status.Status;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.slf4j.Marker;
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

import static ch.qos.logback.classic.kryo.EventSizeLimiter.*;
import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;

public class EventSizeLimiterTest {

    LoggerContext loggerContext = new LoggerContext();
    Logger logger;
    List<String> warnings = new ArrayList<>();
    EventSizeLimiter limiter = new EventSizeLimiter(warnings::add);

    @BeforeEach
    public void setUp() {
        loggerContext.setName("EventSizeLimiterTest");
        loggerContext.setMDCAdapter(new LogbackMDCAdapter());
        logger = loggerContext.getLogger("a.b.C");
    }

    @Test
    public void eventWithinTheLimitsIsNotCopied() {
        LoggingEvent event = event("m".repeat(MAX_MESSAGE), new RuntimeException("x", new Exception("y")),
                "a".repeat(MAX_ARGUMENTS_TOTAL), 1, null);
        event.setMDCPropertyMap(mdc(MAX_MDC_ENTRIES, "v"));
        event.addKeyValuePair(new KeyValuePair("k".repeat(MAX_KVP_KEY), "v".repeat(MAX_KVP_VALUES_TOTAL)));
        event.addMarker(marker("n".repeat(MAX_MARKER_NAME)));
        LoggingEventKryoVO vo = new LoggingEventKryoVO(event);
        IThrowableProxy throwable = vo.throwableProxyVO;

        limiter.limit(vo);
        assertSame(event.getMessage(), vo.message);
        assertSame(event.getArgumentArray(), vo.argumentArray);
        assertSame(event.getMDCPropertyMap(), vo.mdcPropertyMap);
        assertSame(event.getKeyValuePairs(), vo.keyValuePairList);
        assertSame(event.getMarkerList(), vo.markerList);
        assertSame(throwable, vo.throwableProxyVO);
        assertEquals(List.of(), warnings);
    }

    @Test
    public void truncateCountsTheMarkerAndKeepsSurrogatePairs() {
        assertEquals("a".repeat(100), EventSizeLimiter.truncate("a".repeat(100), 100));
        String marker = "...[truncated: 101 chars]";
        assertEquals("a".repeat(100 - marker.length()) + marker, EventSizeLimiter.truncate("a".repeat(101), 100));

        marker = "...[truncated: 200 chars]";
        String emojis = "\uD83D\uDE00".repeat(100);
        // 100 - 25 = 75 is odd: the cut would fall within a pair
        assertEquals(emojis.substring(0, 74) + marker, EventSizeLimiter.truncate(emojis, 100));
    }

    @Test
    public void namesAndMessage() {
        LoggingEvent event = event("m".repeat(MAX_MESSAGE + 1), null);
        event.setThreadName("t".repeat(1000));
        event.setLoggerName("l".repeat(1000));
        LoggingEventKryoVO vo = limit(event);
        assertEquals(MAX_MESSAGE, vo.message.length());
        assertTrue(vo.message.endsWith("m...[truncated: 32769 chars]"));
        assertEquals(MAX_THREAD_NAME, vo.threadName.length());
        assertEquals(MAX_LOGGER_NAME, vo.loggerName.length());
        assertEquals(3, warnings.size());
    }

    /** The case of a user who inadvertently logs a large value next to small ones. */
    @Test
    public void largeArgumentDoesNotDisplaceSmallOnes() {
        Object[] arguments = { "b".repeat(5_000_000), "order-42", 7, null, "alice" };
        Object[] original = arguments.clone();
        Object[] limited = limit(event("{} {} {} {} {}", null, arguments)).argumentArray;

        assertEquals(MAX_ARGUMENTS_TOTAL - "order-42".length() - "alice".length(), ((String) limited[0]).length());
        assertTrue(((String) limited[0]).endsWith("b...[truncated: 5000000 chars]"));
        assertArrayEquals(new Object[] { "order-42", 7, null, "alice" }, Arrays.copyOfRange(limited, 1, 5));
        assertArrayEquals(original, arguments, "the event's own array must not change");
    }

    @Test
    public void largeArgumentsShareWhatTheSmallOnesLeave() {
        Object[] limited = limit(event("", null, "a".repeat(50_000), "s".repeat(768), "b".repeat(40_000))).argumentArray;
        assertEquals(16_000, ((String) limited[0]).length());
        assertEquals(768, ((String) limited[1]).length());
        assertEquals(16_000, ((String) limited[2]).length());
    }

    @Test
    public void argumentCount() {
        Object[] arguments = new Object[100];
        Arrays.setAll(arguments, i -> i);
        assertArrayEquals(Arrays.copyOf(arguments, MAX_ARGUMENTS), limit(event("", null, arguments)).argumentArray);
    }

    @Test
    public void keyValuePairs() {
        LoggingEvent event = event("", null);
        event.addKeyValuePair(new KeyValuePair("k".repeat(1000), new StringBuilder("v".repeat(100_000))));
        event.addKeyValuePair(new KeyValuePair("number", 5));
        event.addKeyValuePair(new KeyValuePair("null", null));
        for (int i = 0; i < 50; i++) {
            event.addKeyValuePair(new KeyValuePair("k" + i, "v"));
        }
        List<KeyValuePair> limited = limit(event).keyValuePairList;
        assertEquals(MAX_KEY_VALUE_PAIRS, limited.size());
        assertEquals(MAX_KVP_KEY, limited.get(0).key.length());
        assertEquals(MAX_KVP_VALUES_TOTAL - (MAX_KEY_VALUE_PAIRS - 3), ((String) limited.get(0).value).length());
        assertEquals(new KeyValuePair("number", 5), limited.get(1));
        assertNull(limited.get(2).value);
        assertEquals(new KeyValuePair("k0", "v"), limited.get(3));
        assertEquals(53, event.getKeyValuePairs().size());
    }

    @Test
    public void mdcValues() {
        LoggingEvent event = event("", null);
        Map<String, String> mdc = Map.of("token", "t".repeat(10_000), "requestId", "r-17", "k".repeat(300), "v");
        event.setMDCPropertyMap(mdc);
        Map<String, String> limited = limit(event).mdcPropertyMap;
        assertEquals(3, limited.size());
        assertEquals("r-17", limited.get("requestId"));
        assertEquals(MAX_MDC_VALUES_TOTAL - 5, limited.get("token").length());
        assertEquals("v", limited.get(EventSizeLimiter.truncate("k".repeat(300), MAX_MDC_KEY)));
    }

    @Test
    public void mdcEntryCount() {
        LoggingEvent event = event("", null);
        event.setMDCPropertyMap(mdc(100, "v"));
        Map<String, String> limited = limit(event).mdcPropertyMap;
        assertEquals(MAX_MDC_ENTRIES, limited.size());
        assertEquals(100, event.getMDCPropertyMap().size());
        assertEquals(1, warnings.size());
        assertTrue(warnings.get(0).contains("[a.b.C]") && warnings.get(0).contains("Omitted keys include [key"),
                warnings.get(0));
    }

    @Test
    public void markers() {
        LoggingEvent event = event("", null);
        Marker large = marker("n".repeat(1000));
        event.addMarker(large);
        for (int i = 0; i < 50; i++) {
            event.addMarker(marker("M" + i));
        }
        List<Marker> limited = limit(event).markerList;
        assertEquals(MAX_MARKERS, limited.size());
        assertEquals(MAX_MARKER_NAME, limited.get(0).getName().length());
        assertEquals("M0", limited.get(1).getName());
        assertEquals(1000, large.getName().length());
    }

    @Test
    public void callerData() {
        LoggingEvent event = event("", null);
        StackTraceElement[] callerData = frames(100);
        event.setCallerData(callerData);
        assertArrayEquals(Arrays.copyOf(callerData, MAX_CALLER_DATA), limit(event).callerData);
    }

    @Test
    public void throwableMessageAndFrames() {
        Throwable cause = new Exception("c".repeat(10_000));
        cause.setStackTrace(frames(2000));
        Throwable top = new Exception("top", cause);
        top.setStackTrace(frames(2000));
        IThrowableProxy limited = limit(event("", top)).throwableProxyVO;
        assertEquals("top", limited.getMessage());
        assertEquals(MAX_STACK_FRAMES, limited.getStackTraceElementProxyArray().length);
        IThrowableProxy limitedCause = limited.getCause();
        assertEquals(MAX_THROWABLE_MESSAGE, limitedCause.getMessage().length());
        assertEquals(MAX_STACK_FRAMES, limitedCause.getStackTraceElementProxyArray().length);
        // all 2000 frames are common, 976 of them were cut
        assertEquals(MAX_STACK_FRAMES, limitedCause.getCommonFrames());
    }

    @Test
    public void longCauseChainKeepsTheRootCause() {
        Throwable t = new Exception("root");
        for (int i = 19; i >= 1; i--) {
            t = new Exception("level " + i, t);
        }
        List<String> messages = new ArrayList<>();
        for (IThrowableProxy p = limit(event("", t)).throwableProxyVO; p != null; p = p.getCause()) {
            messages.add(p.getMessage());
        }
        assertEquals(List.of("level 1", "level 2", "level 3", "level 4", "level 5", "root"), messages);
    }

    @Test
    public void longCauseChainLeavesRoomForSuppressedExceptions() {
        Throwable t = new Exception("root");
        for (int i = 19; i >= 1; i--) {
            t = new Exception("level " + i, t);
        }
        t.addSuppressed(new Exception("s0"));
        t.addSuppressed(new Exception("s1"));
        IThrowableProxy limited = limit(event("", t)).throwableProxyVO;
        assertEquals(2, limited.getSuppressed().length);
        assertEquals("s0", limited.getSuppressed()[0].getMessage());
        assertEquals("s1", limited.getSuppressed()[1].getMessage());
        assertEquals(MAX_THROWABLES, count(limited));
    }

    @Test
    public void suppressedExceptions() {
        Throwable cause = new Exception("cause");
        Throwable top = new Exception("top", cause);
        for (int i = 0; i < 20; i++) {
            cause.addSuppressed(new Exception("c" + i));
            Throwable suppressed = new Exception("s" + i);
            for (int j = 0; j < 20; j++) {
                suppressed.addSuppressed(new Exception("s" + i + "." + j));
            }
            top.addSuppressed(suppressed);
        }
        IThrowableProxy limited = limit(event("", top)).throwableProxyVO;
        // top, cause with 2 suppressed, s0 with 2 of its own: 7, which leaves room for s1 alone
        assertEquals(MAX_SUPPRESSED, limited.getCause().getSuppressed().length);
        assertEquals(MAX_SUPPRESSED, limited.getSuppressed().length);
        assertEquals(MAX_SUPPRESSED, limited.getSuppressed()[0].getSuppressed().length);
        assertEquals(0, limited.getSuppressed()[1].getSuppressed().length);
        assertEquals(MAX_THROWABLES, count(limited));
    }

    @Test
    public void oneWarningPerField() {
        for (int i = 0; i < 10; i++) {
            limit(event("m".repeat(MAX_MESSAGE + 1), null));
        }
        assertEquals(1, warnings.size());
    }

    /** Through the encoder, all limits exceeded at once; the event must round-trip as limited. */
    @Test
    public void encoderAppliesTheLimits() throws IOException {
        Throwable throwable = new Exception("e".repeat(10_000));
        throwable.setStackTrace(frames(50));
        LoggingEvent event = event("m".repeat(1_000_000), throwable, "a".repeat(1_000_000), "small");
        event.setMDCPropertyMap(mdc(100, "v".repeat(1000)));
        event.addKeyValuePair(new KeyValuePair("k", "v".repeat(1_000_000)));
        event.addMarker(marker("n".repeat(1000)));
        LoggingEventKryoVO expected = limit(event);

        KryoEncoder encoder = new KryoEncoder();
        encoder.setContext(loggerContext);
        encoder.start();
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        out.write(encoder.headerBytes());
        out.write(encoder.encode(event));
        out.write(encoder.footerBytes());
        List<LoggingEventKryoVO> decoded =
                new KryoDecoder(new ByteArrayInputStream(out.toByteArray())).decodeAsList();
        assertEquals(List.of(expected), decoded);
        assertEquals(expected.getThrowableProxy().getMessage(), decoded.get(0).getThrowableProxy().getMessage());
        assertEquals(warnings.size(), loggerContext.getStatusManager().getCopyOfStatusList().stream()
                .filter(s -> s.getLevel() == Status.WARN).count());
    }

    private LoggingEventKryoVO limit(LoggingEvent event) {
        LoggingEventKryoVO vo = new LoggingEventKryoVO(event);
        limiter.limit(vo);
        return vo;
    }

    private LoggingEvent event(String message, Throwable throwable, Object... arguments) {
        return new LoggingEvent("fqcn", logger, Level.INFO, message, throwable, arguments);
    }

    private static Map<String, String> mdc(int size, String value) {
        Map<String, String> map = new HashMap<>();
        for (int i = 0; i < size; i++) {
            map.put("key" + i, value);
        }
        return map;
    }

    private static Marker marker(String name) {
        return new BasicMarkerFactory().getDetachedMarker(name);
    }

    private static StackTraceElement[] frames(int count) {
        StackTraceElement[] frames = new StackTraceElement[count];
        Arrays.setAll(frames, i -> new StackTraceElement("C", "m", "C.java", i));
        return frames;
    }

    private static int count(IThrowableProxy throwable) {
        if (throwable == null) {
            return 0;
        }
        int count = 1 + count(throwable.getCause());
        for (IThrowableProxy suppressed : throwable.getSuppressed()) {
            count += count(suppressed);
        }
        return count;
    }
}
