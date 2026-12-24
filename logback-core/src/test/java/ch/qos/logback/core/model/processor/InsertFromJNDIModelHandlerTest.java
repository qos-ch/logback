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
package ch.qos.logback.core.model.processor;

import static org.junit.jupiter.api.Assertions.assertEquals;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import ch.qos.logback.core.Context;
import ch.qos.logback.core.ContextBase;
import ch.qos.logback.core.model.InsertFromJNDIModel;
import ch.qos.logback.core.status.Status;
import ch.qos.logback.core.status.testUtil.StatusChecker;
import ch.qos.logback.core.testUtil.CoreTestConstants;
import ch.qos.logback.core.testUtil.MockInitialContext;
import ch.qos.logback.core.testUtil.MockInitialContextFactory;

public class InsertFromJNDIModelHandlerTest {

    static final String PASSWORD_ENV_ENTRY = "java:comp/env/db/password";
    static final String PLAIN_ENV_ENTRY = "java:comp/env/appName";

    Context context = new ContextBase();
    StatusChecker checker = new StatusChecker(context);
    ModelInterpretationContext mic = new ModelInterpretationContext(context);
    InsertFromJNDIModelHandler handler = new InsertFromJNDIModelHandler(context);

    @BeforeEach
    public void setUp() {
        MockInitialContextFactory.initialize();
        MockInitialContext initialContext = MockInitialContextFactory.getContext();
        initialContext.map.put(PASSWORD_ENV_ENTRY, "s3cr3t");
        initialContext.map.put(PLAIN_ENV_ENTRY, "myApp");
        // the property must be set after the mock is in place
        System.setProperty(CoreTestConstants.JAVA_NAMING_FACTORY_INITIAL,
                MockInitialContextFactory.class.getName());
    }

    @AfterEach
    public void tearDown() {
        System.clearProperty(CoreTestConstants.JAVA_NAMING_FACTORY_INITIAL);
    }

    private void handle(String envEntryName, String as) {
        InsertFromJNDIModel model = new InsertFromJNDIModel();
        model.setEnvEntryName(envEntryName);
        model.setAs(as);
        handler.detachedHandle(mic, model);
    }

    @Test
    public void plainValueIsReported() {
        handle(PLAIN_ENV_ENTRY, "appName");
        assertEquals("myApp", mic.getProperty("appName"));
        checker.assertContainsMatch(Status.INFO, "Setting variable \\[appName\\] to \\[myApp\\]");
    }

    @Test
    public void confidentialKeyIsBlurred() {
        handle(PLAIN_ENV_ENTRY, "appPassword");
        assertEquals("myApp", mic.getProperty("appPassword"));
        checker.assertNoMatch(".*myApp.*");
        checker.assertContainsMatch(Status.INFO, "Setting variable \\[appPassword\\] to \\[\\*\\*\\*\\*\\*\\*\\]");
    }

    @Test
    public void confidentialEnvEntryNameIsBlurred() {
        handle(PASSWORD_ENV_ENTRY, "dbCredential");
        assertEquals("s3cr3t", mic.getProperty("dbCredential"));
        checker.assertNoMatch(".*s3cr3t.*");
        checker.assertContainsMatch(Status.INFO, "Setting variable \\[dbCredential\\] to \\[\\*\\*\\*\\*\\*\\*\\]");
    }
}
