/*
 * Logback: the reliable, generic, fast and flexible logging framework.
 * Copyright (C) 1999-2026, QOS.ch. All rights reserved.
 *
 * This program and the accompanying materials are dual-licensed under
 * either the terms of the Eclipse Public License v2.0 as published by
 * the Eclipse Foundation
 *
 *   or (at your option) any later version) the GNU Lesser General Public License version 2.1
 * as published by the Free Software Foundation.
 */

package ch.qos.logback.core.pattern;

import ch.qos.logback.core.ContextBase;
import ch.qos.logback.core.status.Status;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class ReplacingCompositeConverterTest {

    // an unclosed character class, the way a mistyped pattern looks
    @Test
    void anInvalidRegularExpressionIsAnErrorAndNotAnException() {
        ContextBase context = new ContextBase();
        ReplacingCompositeConverter<Object> converter = new ReplacingCompositeConverter<>();
        converter.setContext(context);
        converter.setOptionList(List.of("[", "x"));

        assertDoesNotThrow(converter::start);

        assertFalse(converter.isStarted(), "a converter that could not compile its expression must not start");
        assertEquals("abc", converter.transform(null, "abc"), "the rest of the pattern keeps working");
        assertTrue(context.getStatusManager().getCopyOfStatusList().stream()
                .anyMatch(status -> status.getLevel() == Status.ERROR
                        && status.getMessage().contains("could not compile the regular expression")),
                "an invalid expression should be an error status");
    }
}
