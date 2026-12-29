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

package ch.qos.logback.core.model.util;

import ch.qos.logback.core.ContextBase;
import ch.qos.logback.core.model.PropertyModel;
import ch.qos.logback.core.model.processor.ModelInterpretationContext;
import ch.qos.logback.core.status.Status;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertTrue;

class PropertyModelHandlerHelperTest {

    // the file has a malformed \\u escape, which Properties.load reports as an IllegalArgumentException
    @Test
    void malformedEscapeInAResourceIsAnErrorAndNotAnException() {
        ContextBase context = new ContextBase();
        ModelInterpretationContext mic = new ModelInterpretationContext(context);
        PropertyModel propertyModel = new PropertyModel();
        propertyModel.setResource("malformed-escape.properties");

        PropertyModelHandlerHelper helper = new PropertyModelHandlerHelper(mic);
        // the handler sets the context before it uses the helper, see PropertyModelHandler.handle
        helper.setContext(context);

        assertDoesNotThrow(() -> helper.handlePropertyModel(mic, propertyModel));

        assertTrue(context.getStatusManager().getCopyOfStatusList().stream()
                .anyMatch(status -> status.getLevel() == Status.ERROR
                        && status.getMessage().contains("Could not read resource file")),
                "a malformed resource should be an error status, the way a malformed file is");
    }
}
