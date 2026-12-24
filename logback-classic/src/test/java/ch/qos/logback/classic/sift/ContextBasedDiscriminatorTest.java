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
package ch.qos.logback.classic.sift;

import ch.qos.logback.classic.Level;
import ch.qos.logback.classic.Logger;
import ch.qos.logback.classic.LoggerContext;
import ch.qos.logback.classic.spi.LoggingEvent;
import ch.qos.logback.classic.util.LogbackMDCAdapter;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

public class ContextBasedDiscriminatorTest {

    static final String DEFAULT_VAL = "DEFAULT_VAL";

    LoggerContext loggerContext = new LoggerContext();
    Logger logger = loggerContext.getLogger(this.getClass());
    ContextBasedDiscriminator discriminator = new ContextBasedDiscriminator();

    @BeforeEach
    public void setUp() {
        loggerContext.setMDCAdapter(new LogbackMDCAdapter());
        discriminator.setContext(loggerContext);
        discriminator.setDefaultValue(DEFAULT_VAL);
        discriminator.start();
        assertTrue(discriminator.isStarted());
    }

    @Test
    public void validName() {
        assertEquals("myApp-1.0", discriminatingValueForContextName("myApp-1.0"));
    }

    @Test
    public void forbiddenNameYieldsDefaultValue() {
        assertEquals(DEFAULT_VAL, discriminatingValueForContextName("../myApp"));
    }

    @Test
    public void nullNameYieldsDefaultValue() {
        assertEquals(DEFAULT_VAL, discriminatingValueForContextName(null));
    }

    private String discriminatingValueForContextName(String contextName) {
        // the event captures the context name at construction time
        loggerContext.setName(contextName);
        LoggingEvent event = new LoggingEvent("a", logger, Level.DEBUG, "", null, null);
        return discriminator.getDiscriminatingValue(event);
    }
}
