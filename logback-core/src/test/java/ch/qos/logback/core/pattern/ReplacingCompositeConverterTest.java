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
package ch.qos.logback.core.pattern;

import ch.qos.logback.core.Context;
import ch.qos.logback.core.ContextBase;
import ch.qos.logback.core.status.Status;
import ch.qos.logback.core.status.testUtil.StatusChecker;
import org.junit.jupiter.api.Test;

import java.util.Arrays;
import java.util.regex.PatternSyntaxException;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

public class ReplacingCompositeConverterTest {

    @Test
    public void invalidRegexShouldReportErrorWithoutAbortingConfiguration() {
        Context context = new ContextBase();
        ReplacingCompositeConverter<Object> converter = new ReplacingCompositeConverter<Object>();
        converter.setContext(context);
        converter.setOptionList(Arrays.asList("[", "x"));

        converter.start();

        assertFalse(converter.isStarted());
        StatusChecker checker = new StatusChecker(context.getStatusManager());
        checker.assertContainsMatch(Status.ERROR, "Invalid regular expression");
        checker.assertContainsException(PatternSyntaxException.class);
    }

    @Test
    public void validRegexShouldStillTransform() {
        Context context = new ContextBase();
        ReplacingCompositeConverter<Object> converter = new ReplacingCompositeConverter<Object>();
        converter.setContext(context);
        converter.setOptionList(Arrays.asList("o", "0"));

        converter.start();

        assertTrue(converter.isStarted());
        converter.setChildConverter(new Converter<Object>() {
            @Override
            public String convert(Object event) {
                return "foo";
            }
        });
        assertEquals("f00", converter.convert(null));
        new StatusChecker(context.getStatusManager()).assertIsErrorFree();
    }
}
