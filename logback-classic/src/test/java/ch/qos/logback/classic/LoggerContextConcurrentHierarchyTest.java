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

package ch.qos.logback.classic;

import java.util.ArrayList;
import java.util.List;
import java.util.Random;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ConcurrentMap;
import java.util.concurrent.CyclicBarrier;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;

import ch.qos.logback.classic.spi.ILoggingEvent;
import ch.qos.logback.core.AppenderBase;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Checks that the logger hierarchy stays consistent when loggers are created
 * while other threads change levels or reset the context.
 */
public class LoggerContextConcurrentHierarchyTest {

    static final int CREATOR_COUNT = 6;
    static final int LOGGERS_PER_CREATOR = 1500;
    static final int ROUNDS = 40;

    @Test
    @Timeout(value = 60)
    public void createWhileChangingLevels() throws Exception {
        for (int round = 0; round < ROUNDS; round++) {
            createLoggersConcurrently(round, false);
        }
    }

    // see http://jira.qos.ch/browse/LOGBACK-397
    @Test
    @Timeout(value = 60)
    public void createWhileResetting() throws Exception {
        for (int round = 0; round < ROUNDS; round++) {
            createLoggersConcurrently(round, true);
        }
    }

    // reset() must not hold a lock needed by getLogger() while it stops appenders
    @Test
    @Timeout(value = 60)
    public void createFromAnotherThreadWhileAppenderIsStopping() {
        LoggerContext loggerContext = new LoggerContext();
        AtomicBoolean created = new AtomicBoolean();

        AppenderBase<ILoggingEvent> appender = new AppenderBase<ILoggingEvent>() {
            @Override
            protected void append(ILoggingEvent event) {
            }

            @Override
            public void stop() {
                super.stop();
                Thread thread = new Thread(() -> {
                    loggerContext.getLogger("newTopLevel");
                    loggerContext.getLogger("a.newChild");
                    loggerContext.getLogger("a.b.newChild");
                    created.set(true);
                });
                thread.setDaemon(true);
                thread.start();
                try {
                    thread.join(5000);
                } catch (InterruptedException e) {
                    Thread.currentThread().interrupt();
                }
            }
        };
        appender.setContext(loggerContext);
        appender.start();
        loggerContext.getLogger("a.b").addAppender(appender);

        loggerContext.reset();
        assertTrue(created.get(), "getLogger() was blocked while an appender was being stopped");
    }

    private void createLoggersConcurrently(int seed, boolean reset) throws Exception {
        LoggerContext loggerContext = new LoggerContext();
        ConcurrentMap<String, Logger> seen = new ConcurrentHashMap<>();
        CyclicBarrier barrier = new CyclicBarrier(CREATOR_COUNT + 1);
        AtomicBoolean done = new AtomicBoolean();
        ExecutorService executor = Executors.newFixedThreadPool(CREATOR_COUNT + 1);
        try {
            List<Future<?>> creators = new ArrayList<>();
            for (int i = 0; i < CREATOR_COUNT; i++) {
                Random random = new Random(seed * 31L + i);
                creators.add(executor.submit(() -> {
                    barrier.await();
                    for (int k = 0; k < LOGGERS_PER_CREATOR; k++) {
                        String name = "com.p" + random.nextInt(4) + ".C" + random.nextInt(1000);
                        Logger logger = loggerContext.getLogger(name);
                        Logger previous = seen.putIfAbsent(name, logger);
                        if (previous != null) {
                            assertSame(previous, logger);
                        }
                    }
                    return null;
                }));
            }
            Future<?> modifier = executor.submit(() -> {
                Level[] levels = { Level.INFO, Level.WARN, null, Level.TRACE };
                Random random = new Random(seed);
                barrier.await();
                while (!done.get()) {
                    loggerContext.getLogger("com.p" + random.nextInt(4)).setLevel(levels[random.nextInt(4)]);
                    if (reset) {
                        loggerContext.reset();
                    }
                }
                return null;
            });
            // get() rethrows failures such as ConcurrentModificationException
            for (Future<?> creator : creators) {
                creator.get(30, TimeUnit.SECONDS);
            }
            done.set(true);
            modifier.get(30, TimeUnit.SECONDS);
        } finally {
            done.set(true);
            executor.shutdownNow();
        }

        List<Logger> loggers = loggerContext.getLoggerList();
        assertEquals(loggers.size(), loggerContext.size());

        // a level set on the root logger reaches every logger, unless one is missing
        // from its parent's list of children
        for (Logger logger : loggers) {
            if (!Logger.ROOT_LOGGER_NAME.equals(logger.getName())) {
                logger.setLevel(null);
            }
        }
        loggerContext.getLogger(Logger.ROOT_LOGGER_NAME).setLevel(Level.ERROR);
        for (Logger logger : loggers) {
            assertEquals(Level.ERROR, logger.getEffectiveLevel(), logger.getName());
        }
    }
}
