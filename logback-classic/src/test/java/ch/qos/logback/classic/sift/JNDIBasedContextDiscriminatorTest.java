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
import ch.qos.logback.classic.selector.ContextSelector;
import ch.qos.logback.classic.selector.DefaultContextSelector;
import ch.qos.logback.classic.spi.LoggingEvent;
import ch.qos.logback.classic.util.ContextSelectorStaticBinder;
import ch.qos.logback.classic.util.LogbackMDCAdapter;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.lang.reflect.Field;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

public class JNDIBasedContextDiscriminatorTest {

    static final String DEFAULT_VAL = "DEFAULT_VAL";

    // the context returned by the context selector
    LoggerContext selectedContext = new LoggerContext();

    // The context of the logging event. Its name differs from that of selectedContext.
    LoggerContext eventContext = new LoggerContext();
    Logger logger = eventContext.getLogger(this.getClass());

    JNDIBasedContextDiscriminator discriminator = new JNDIBasedContextDiscriminator();
    ContextSelector previousSelector;

    @BeforeEach
    public void setUp() throws ReflectiveOperationException {
        previousSelector = ContextSelectorStaticBinder.getSingleton().getContextSelector();
        setContextSelector(new DefaultContextSelector(selectedContext));

        eventContext.setName("eventContext");
        eventContext.setMDCAdapter(new LogbackMDCAdapter());
        discriminator.setContext(eventContext);
        discriminator.setDefaultValue(DEFAULT_VAL);
        discriminator.start();
        assertTrue(discriminator.isStarted());
    }

    @AfterEach
    public void tearDown() throws ReflectiveOperationException {
        setContextSelector(previousSelector);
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
        selectedContext.setName(contextName);
        LoggingEvent event = new LoggingEvent("a", logger, Level.DEBUG, "", null, null);
        return discriminator.getDiscriminatingValue(event);
    }

    /**
     * Sets the selector by reflection, since ContextSelectorStaticBinder.init() would
     * permanently bind the singleton to the key passed by this test.
     */
    private static void setContextSelector(ContextSelector selector) throws ReflectiveOperationException {
        Field field = ContextSelectorStaticBinder.class.getDeclaredField("contextSelector");
        field.setAccessible(true);
        field.set(ContextSelectorStaticBinder.getSingleton(), selector);
    }
}
