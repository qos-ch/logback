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
import com.esotericsoftware.kryo.kryo5.KryoException;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;

/**
 * An event which cannot be encoded must not affect the events that follow.
 */
public class EncodeFailureTest {

    /** Long enough to be compressed, thus to go through the shared deflate stream. */
    static final String LONG_A = "a".repeat(300);
    static final String LONG_B = "b".repeat(300);

    LoggerContext loggerContext = new LoggerContext();
    Logger logger;
    KryoEncoder encoder = new KryoEncoder();
    ByteArrayOutputStream out = new ByteArrayOutputStream();
    List<String> decoded = new ArrayList<>();
    int epochs = 0;

    @BeforeEach
    public void setUp() {
        loggerContext.setName("EncodeFailureTest");
        loggerContext.setMDCAdapter(new LogbackMDCAdapter());
        logger = loggerContext.getLogger(EncodeFailureTest.class);
        encoder.setContext(loggerContext);
    }

    @ParameterizedTest
    @ValueSource(ints = {5, 6})
    public void eventsAfterAFailureAreDecoded(int streamVersion) throws IOException {
        encoder.allowStreamVersion5ForTesting = true;
        encoder.setStreamVersion(streamVersion);
        begin();
        log(LONG_A);
        logUnencodable("failed");
        logUnencodable("failed again");
        // also in the failed events: the ids they were given must not be referred to
        log(LONG_B);
        log(LONG_A);
        log("short");
        assertDecoded(LONG_A, LONG_B, LONG_A, "short");
        assertEquals(2, epochs);
    }

    @Test
    public void failureOfTheFirstEventKeepsTheEpoch() throws IOException {
        begin();
        logUnencodable("failed");
        log(LONG_A);
        log(LONG_B);
        assertDecoded(LONG_A, LONG_B);
        assertEquals(1, epochs);
    }

    @Test
    public void failureOfTheLastEvent() throws IOException {
        begin();
        log(LONG_A);
        logUnencodable("failed");
        assertDecoded(LONG_A);
        assertEquals(1, epochs);
    }

    @Test
    public void failuresAroundEpochResets() throws IOException {
        encoder.setMaxEventsBeforeReset(2);
        begin();
        log("1");
        logUnencodable("failed");
        log("2");
        log("3"); // second event of its epoch: reset
        logUnencodable("failed, first of its epoch");
        log("4");
        log("5");
        assertDecoded("1", "2", "3", "4", "5");
        assertEquals(4, epochs);
    }

    /** With epochs of one event, the same output holds an abandoned epoch's end and a reset. */
    @Test
    public void failuresWithSingleEventEpochs() throws IOException {
        encoder.setMaxEventsBeforeReset(1);
        begin();
        log("1");
        logUnencodable("failed");
        log("2");
        assertDecoded("1", "2");
    }

    private void begin() throws IOException {
        encoder.start();
        out.write(encoder.headerBytes());
    }

    private void log(String message) throws IOException {
        out.write(encoder.encode(event(message, Map.of())));
    }

    /**
     * Logs an event that overflows the encoder's buffer, after its message and an MDC value went
     * through the id cache and the deflate stream. Caller data is not compressed and its names
     * are not truncated.
     */
    private void logUnencodable(String message) {
        LoggingEvent event = event(message + LONG_A, Map.of("k", LONG_B));
        event.setCallerData(new StackTraceElement[] {
                new StackTraceElement("C", "m".repeat(KryoEncoder.MAX_BUFFER_SIZE), "C.java", 1) });
        assertThrows(KryoException.class, () -> encoder.encode(event));
    }

    private LoggingEvent event(String message, Map<String, String> mdc) {
        LoggingEvent event = new LoggingEvent("fqcn", logger, Level.INFO, message, null, null);
        event.setMDCPropertyMap(mdc);
        return event;
    }

    private void assertDecoded(String... expected) throws IOException {
        out.write(encoder.footerBytes());
        KryoDecoder decoder = KryoDecoderTestUtil.acceptV5(new KryoDecoder(new ByteArrayInputStream(out.toByteArray())));
        decoder.setEpochListener((offset, firstOrdinal) -> epochs++);
        KryoDecoder.DecodeStats stats = decoder.decodeWithConsumer(e -> decoded.add(e.getMessage()));
        assertEquals(List.of(expected), decoded);
        assertFalse(stats.truncated());
        assertEquals(out.size(), stats.bytesConsumed());
    }
}
