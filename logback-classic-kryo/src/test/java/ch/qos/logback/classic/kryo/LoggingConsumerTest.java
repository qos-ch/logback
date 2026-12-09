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

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import ch.qos.logback.classic.Level;
import ch.qos.logback.classic.LoggerContext;
import ch.qos.logback.classic.util.LogbackMDCAdapter;
import ch.qos.logback.classic.util.LoggerNameUtil;

/**
 * The logger name of a decoded event picks which loggers the receiving context creates and
 * keeps, so an over long name must not reach the hierarchy.
 */
public class LoggingConsumerTest {

    private LoggerContext loggerContext;
    private LoggingConsumer consumer;

    @BeforeEach
    public void setUp() {
        loggerContext = new LoggerContext();
        loggerContext.setMDCAdapter(new LogbackMDCAdapter());
        consumer = new LoggingConsumer(loggerContext);
    }

    @AfterEach
    public void tearDown() {
        loggerContext.stop();
    }

    @Test
    public void overLongLoggerNameDoesNotCreateLoggers() {
        String hostileName = dottedName(1000);
        int sizeBefore = loggerContext.getLoggerList().size();

        consumer.accept(event(hostileName));

        assertNull(loggerContext.exists(hostileName));
        assertEquals(sizeBefore, loggerContext.getLoggerList().size());
    }

    @Test
    public void loggerNameOfUsualLengthIsHonored() {
        consumer.accept(event("com.foo.Bar"));

        assertNotNull(loggerContext.exists("com.foo.Bar"));
    }

    private LoggingEventKryoVO event(String loggerName) {
        return new LoggingEventKryoVO.Builder().withLoggerName(loggerName).withLevelInt(Level.INFO_INT)
                .withMessage("hello").withThreadName("decoder").withTimestamp(System.currentTimeMillis()).build();
    }

    /**
     * @return a name of {@code elements} single character elements, longer than
     *         {@link LoggerNameUtil#MAX_FOREIGN_LOGGER_NAME_LENGTH}
     */
    private static String dottedName(int elements) {
        return "a.".repeat(elements - 1) + "a";
    }
}
